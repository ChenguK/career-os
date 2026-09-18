package com.chengukargbo.careeros.narratives;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.narratives.NarrativeDtos.*;
import com.chengukargbo.careeros.narratives.NarrativeEnums.*;
import com.chengukargbo.careeros.profile.*;
import com.chengukargbo.careeros.generation.*;
import org.springframework.beans.factory.annotation.Autowired;

@Service @Transactional
public class ApplicationNarrativeService {
    private final ApplicationRepository applications;private final ApplicantProfileRepository profiles;
    private final GeneratedApplicationResponseRepository responses;private final ApplicationNarrativeSkipRepository skips;
    private final NarrativeSemanticClassifier classifier;private final NarrativePolicyService policies;
    private final ApplicationGenerationContextService generationContexts;
    @Autowired
    public ApplicationNarrativeService(ApplicationRepository applications,ApplicantProfileRepository profiles,
        GeneratedApplicationResponseRepository responses,ApplicationNarrativeSkipRepository skips,
        NarrativeSemanticClassifier classifier,NarrativePolicyService policies,ApplicationGenerationContextService generationContexts){this.applications=applications;this.profiles=profiles;
        this.responses=responses;this.skips=skips;this.classifier=classifier;this.policies=policies;
        this.generationContexts=generationContexts;}

    public ApplicationNarrativeService(ApplicationRepository a,ApplicantProfileRepository p,GeneratedApplicationResponseRepository r,ApplicationNarrativeSkipRepository s,NarrativeSemanticClassifier c,NarrativePolicyService n){this(a,p,r,s,c,n,null);}

    @Transactional(readOnly=true) public ClassificationResponse classify(ClassificationRequest request){var c=classifier.classify(request.label(),request.prompt());
        var p=profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).map(ApplicantProfile::getNarrativePolicy)
            .orElse(ApplicantProfile.NarrativePolicy.ASK_ME);var r=policies.evaluate(request.providerRequired(),p);
        return new ClassificationResponse(c.category(),c.confidence(),c.reviewRequired(),r.providerRequired(),r.policyRequired(),r.needsUserDecision());}

    @Transactional(readOnly=true) public GenerationAssessment assessGeneration(Long applicationId){Application app=find(applicationId);
        ApplicantProfile profile=profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElse(null);List<GenerationBlocker> blockers=new ArrayList<>();
        String jd=app.getJobOpportunity().getJobDescription();
        String jobFingerprint=generationContexts==null?hash(jd):generationContexts.currentJobFingerprint(applicationId);
        if(blank(jobFingerprint))blockers.add(GenerationBlocker.MISSING_AUTHORITATIVE_JOB_DESCRIPTION);
        String instructions=profile==null?null:profile.getCoverLetterInstructions();
        var resume=app.getResumeMaterial();if(resume==null&&profile!=null)resume=profile.getDefaultResumeMaterial();
        if(profile==null||!profile.isVerified()||resume==null||generationContexts==null||!generationContexts.trustedResumeAvailable(resume.getId(),resume.getContentSha256()))blockers.add(GenerationBlocker.MISSING_AUTHORITATIVE_RESUME_CONTENT);
        return new GenerationAssessment(blockers.isEmpty(),List.copyOf(blockers),jobFingerprint,profileHash(profile),hash(instructions),resumeHash(app));
    }

    public List<ResponseView> list(Long applicationId){find(applicationId);List<GeneratedApplicationResponse> values=responses.findByApplicationIdOrderByIdAsc(applicationId);
        for(var value:values)refreshStaleness(value);return values.stream().map(ResponseView::from).toList();}
    public ResponseView edit(Long applicationId,Long id,EditRequest request){GeneratedApplicationResponse value=owned(applicationId,id);String text=required(request.text(),"Response text is required");value.revise(text);return ResponseView.from(responses.save(value));}
    public ResponseView generate(Long applicationId,GenerateRequest request){if(com.chengukargbo.careeros.humanreview.QuestionAssistanceService.classify(request.promptText())!=com.chengukargbo.careeros.humanreview.QuestionAssistanceService.Mode.FULL_AI_ASSISTANCE)throw new BusinessValidationException("Observed authorship restriction requires Human Review");if(generationContexts==null)throw new BusinessValidationException("Trusted generation context is unavailable");Application app=find(applicationId);var context=generationContexts.build(applicationId,request.ephemeralJobDescription(),request.promptText());var classification=classifier.classify(null,request.promptText());var required=policies.evaluate(request.providerRequired(),profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElseThrow().getNarrativePolicy());String text=compose(context,classification.category());var value=new GeneratedApplicationResponse(app,required(request.externalControlId(),"External control identity is required"),required(request.promptText(),"Prompt text is required"),request.providerRequired(),required.policyRequired(),classification.category(),classification.confidence(),context.jobContextFingerprint(),context.resumeDigest(),profileHash(profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElseThrow()),hash(context.coverLetterInstructions()),text);return ResponseView.from(responses.save(value));}
    private String compose(ApplicationGenerationContext c,SemanticCategory category){var jobs=c.resume().employment();var skills=c.resume().skills();String experience=jobs.isEmpty()?"":jobs.stream().limit(2).map(j->j.title()+(j.employer()==null?"":" at "+j.employer())).reduce((a,b)->a+" and "+b).orElse("");String skillText=skills.stream().limit(5).map(com.chengukargbo.careeros.resume.StructuredResume.Skill::name).reduce((a,b)->a+", "+b).orElse("");if(experience.isBlank()&&skillText.isBlank())throw new BusinessValidationException("Trusted resume facts are insufficient for a truthful draft");String role=c.jobContext().role();String company=c.jobContext().company();StringBuilder out=new StringBuilder();if(!experience.isBlank())out.append("My background includes ").append(experience).append(". ");if(!skillText.isBlank())out.append("I have worked with ").append(skillText).append(". ");out.append("That experience is relevant to the ").append(role==null?"role":role).append(company==null?".":" at "+company+".");return out.toString();}
    public ResponseView approve(Long applicationId,Long id){GeneratedApplicationResponse value=owned(applicationId,id);refreshStaleness(value);if(value.getStatus()==ResponseStatus.STALE)throw new BusinessValidationException("Stale narrative must be regenerated before approval");value.approve();return ResponseView.from(responses.save(value));}
    public ResponseView reject(Long applicationId,Long id){GeneratedApplicationResponse value=owned(applicationId,id);value.reject();return ResponseView.from(responses.save(value));}
    public void skip(Long applicationId,SkipRequest request){if(!policies.canSkipForApplication(request.providerRequired()))throw new BusinessValidationException("Employer-required narratives cannot be skipped");
        Application app=find(applicationId);String external=required(request.externalControlId(),"External control identity is required");
        if(skips.findByApplicationIdAndExternalControlId(applicationId,external).isEmpty())skips.save(new ApplicationNarrativeSkip(app,external,normalize(request.reason())));}

    @Transactional(readOnly=true) public Readiness readiness(Long applicationId){List<GeneratedApplicationResponse> values=responses.findByApplicationIdOrderByIdAsc(applicationId);
        long required=values.stream().filter(GeneratedApplicationResponse::isPolicyRequired).count();long satisfied=values.stream().filter(v->v.isPolicyRequired()&&current(v)&&v.getStatus()==ResponseStatus.APPROVED).count();
        Set<String> skipped=new HashSet<>();for(var s:skips.findByApplicationIdOrderByIdAsc(applicationId))skipped.add(s.getExternalControlId());
        long validSkips=values.stream().filter(v->v.isPolicyRequired()&&!v.isProviderRequired()&&skipped.contains(v.getExternalControlId())).count();boolean ready=satisfied+validSkips>=required;
        return new Readiness(ready,ready?null:"BLOCKED_POLICY_REQUIRED_RESPONSE",required,satisfied,validSkips);}
    public void markStaleForAuthorityChanges(){for(var value:responses.findAll())if(!current(value)&&value.getStatus()!=ResponseStatus.STALE){value.stale();responses.save(value);}}

    private boolean current(GeneratedApplicationResponse v){Application app=v.getApplication();ApplicantProfile p=profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElse(null);
        return Objects.equals(v.getJobDescriptionHash(),generationContexts==null?hash(app.getJobOpportunity().getJobDescription()):generationContexts.currentJobFingerprint(app.getId()))
            &&Objects.equals(v.getResumeAuthorityHash(),resumeHash(app))
            &&Objects.equals(v.getProfileAuthorityHash(),profileHash(p))
            &&Objects.equals(v.getInstructionsHash(),hash(p==null?null:p.getCoverLetterInstructions()));}
    private void refreshStaleness(GeneratedApplicationResponse value){if(!current(value))value.stale();}
    private GeneratedApplicationResponse owned(Long applicationId,Long id){GeneratedApplicationResponse v=responses.findById(id).orElseThrow(()->new BusinessValidationException("Narrative response not found"));if(!v.getApplication().getId().equals(applicationId))throw new BusinessValidationException("Narrative response belongs to another application");return v;}
    private Application find(Long id){return applications.findById(id).orElseThrow(()->new ApplicationNotFoundException(id));}
    private String profileHash(ApplicantProfile p){if(p==null)return null;return hash(String.join("|",safe(p.getFirstName()),safe(p.getLastName()),safe(p.getPreferredName()),safe(p.getEmail()),safe(p.getCity()),safe(p.getStateRegion()),safe(p.getCountry()),safe(p.getPortfolioUrl()),safe(p.getGithubUrl()),safe(p.getLinkedinUrl()),String.valueOf(p.getUpdatedAt())));}
    private String resumeHash(Application app){var material=app.getResumeMaterial();if(material==null)material=profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).map(ApplicantProfile::getDefaultResumeMaterial).orElse(null);return material==null?null:material.getContentSha256();}
    private String hash(String value){if(blank(value))return null;try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    private boolean blank(String v){return v==null||v.isBlank();}private String safe(String v){return v==null?"":v;}private String normalize(String v){return blank(v)?null:v.trim();}
    private String required(String v,String message){if(blank(v))throw new BusinessValidationException(message);return v.trim();}
}

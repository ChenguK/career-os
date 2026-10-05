package com.chengukargbo.careeros.intelligence;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import com.chengukargbo.careeros.generation.*;
import com.chengukargbo.careeros.writing.WritingInstructionClassifier;
import com.chengukargbo.careeros.writing.WritingContent;
import tools.jackson.databind.ObjectMapper;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

/** Bounded, provider-neutral generation. A generated draft is never applicant fact or approval. */
@Service
public class WritingIntelligenceService {
 private WritingIntelligenceStepService steps;
 @org.springframework.beans.factory.annotation.Autowired public void setSteps(WritingIntelligenceStepService value){steps=value;}
 private Result infer(Long app,UUID invocation,String purpose,WritingIntelligenceProvider provider,Request request){try{Result output=provider.generate(request);if(steps!=null)steps.record(app,invocation,purpose,provider,request,output,"GENERATED_REQUIRES_VALIDATION");return output;}catch(Failure failure){if(steps!=null)steps.record(app,invocation,purpose,provider,request,null,failure.code());throw failure;}}
 public record Draft(Long runId,String text,String provider,String model,Request evidencePacket,
   Result firstDraft,Result critic,Result revision,WritingEvidenceVerifier.Outcome factuality,
   boolean automaticRevision,boolean recommended,String policy,List<String> limitations) {}
 private final List<WritingIntelligenceProvider> providers;private final String configured;
 private final ApplicationGenerationContextService contexts;private final ApplicantKnowledgeService knowledge;
 private final WritingStyleService styles;private final WritingEvidenceVerifier verifier;private final JdbcTemplate jdbc;private final ObjectMapper json;
 public WritingIntelligenceService(List<WritingIntelligenceProvider> providers,@Value("${careeros.intelligence.provider:DISABLED}") String configured,ApplicationGenerationContextService contexts,ApplicantKnowledgeService knowledge,WritingStyleService styles,WritingEvidenceVerifier verifier,JdbcTemplate jdbc,ObjectMapper json){this.providers=providers;this.configured=configured;this.contexts=contexts;this.knowledge=knowledge;this.styles=styles;this.verifier=verifier;this.jdbc=jdbc;this.json=json;}
 public boolean available(){return providers.stream().anyMatch(p->p.id().equalsIgnoreCase(configured)&&p.available());}
 public Map<String,Object> status(){var selected=providers.stream().filter(p->p.id().equalsIgnoreCase(configured)).findFirst();return Map.of("available",available(),"provider",configured,"model",selected.map(WritingIntelligenceProvider::model).orElse(""),"externalInference",true,"disclosure","Selected applicant and job evidence is sent to the configured inference provider. No credential or provider-browser session data is included.");}
 private WritingIntelligenceProvider provider(){return providers.stream().filter(p->p.id().equalsIgnoreCase(configured)).findFirst().filter(WritingIntelligenceProvider::available).orElseThrow(()->new Failure("PROVIDER_UNAVAILABLE","Assisted generation is unavailable for the configured provider. Retry after configuration, explicitly choose a basic draft, or write your own."));}
 public Draft coverLetter(Long app,String instruction,String style){return write(app,instruction,"DOCUMENT",Capability.COVER_LETTER_WRITER,style,null);}
 public Draft answer(Long app,Long questionId,String style){var rows=jdbc.queryForList("SELECT question_text,answer_type,approved_answer FROM application_questions WHERE id=? AND application_id=?",questionId,app);if(rows.size()!=1)throw new Failure("QUESTION_UNAVAILABLE","The employer question is unavailable");var q=rows.getFirst();return write(app,(String)q.get("question_text"),(String)q.get("answer_type"),Capability.ANSWER_WRITER,style,(String)q.get("approved_answer"));}
 private Draft write(Long app,String question,String type,Capability capability,String style,String original){
  var policy=new WritingInstructionClassifier().classify(question).policy();
  if(policy==WritingContent.AiPolicy.AI_PROHIBITED)throw new Failure("AI_PROHIBITED","Employer requires personally authored writing. Use verified facts and structural coaching; CareerOS will not generate the response.");
  var context=contexts.build(app,null,question);List<Evidence> evidence=new ArrayList<>();
  var resume=context.resume();
  for(int i=0;i<resume.employment().size();i++){var v=resume.employment().get(i);evidence.add(new Evidence("RESUME:"+context.resumeMaterialId()+":EMPLOYMENT:"+i,"APPLICANT_EMPLOYMENT",json.writeValueAsString(v)));}
  for(int i=0;i<resume.projects().size();i++)evidence.add(new Evidence("RESUME:"+context.resumeMaterialId()+":PROJECT:"+i,"APPLICANT_PROJECT",json.writeValueAsString(resume.projects().get(i))));
  evidence.add(new Evidence("RESUME:"+context.resumeMaterialId()+":SKILLS","APPLICANT_SKILLS",json.writeValueAsString(resume.skills())));
  evidence.add(new Evidence("JOB:"+context.jobContextFingerprint(),"AUTHORITATIVE_JOB_CONTEXT",json.writeValueAsString(context.jobContext())));
  for(String topic:context.jobContext().technologies())for(var v:knowledge.approvedFor(topic)){
   evidence.add(new Evidence("KNOWLEDGE:"+v.id(),"APPLICANT_APPROVED_KNOWLEDGE",v.originalLanguage()));
   if(v.meaning().professionalDuration()!=null&&!v.meaning().professionalDuration().isBlank())evidence.add(new Evidence("KNOWLEDGE:"+v.id()+":PROFESSIONAL","APPLICANT_PROFESSIONAL_DURATION",v.meaning().professionalDuration()));
  }
  if(original!=null&&!original.isBlank())evidence.add(new Evidence("APPLICATION:"+app+":CURRENT_ANSWER","APPLICANT_APPROVED_APPLICATION_ANSWER",original));
  Request request=new Request(capability,question,type,List.copyOf(evidence),styles.selected(style),context.coverLetterInstructions(),null,List.of());
  var provider=provider();UUID invocation=UUID.randomUUID();Result first=infer(app,invocation,"FIRST_DRAFT",provider,request);var facts=verifier.verify(request,first);
  Request critique=new Request(Capability.WRITING_CRITIC,question,type,request.evidence(),request.styleReferences(),request.preferences(),first.text(),facts.findings());
  Result critic=infer(app,invocation,"FIRST_CRITIC",provider,critique),revision=null;boolean revised=false;
  List<String> flags=new ArrayList<>(facts.findings());flags.addAll(critic.criticFindings());
  if(!facts.passed()||critic.revisionRecommended()){
   revision=infer(app,invocation,"SINGLE_REVISION",provider,new Request(capability,question,type,request.evidence(),request.styleReferences(),request.preferences(),first.text(),List.copyOf(flags)));revised=true;facts=verifier.verify(request,revision);
   critic=infer(app,invocation,"FINAL_CRITIC",provider,new Request(Capability.WRITING_CRITIC,question,type,request.evidence(),request.styleReferences(),request.preferences(),revision.text(),facts.findings()));
   // Exactly one revision pass and one final critique; no self-directed/unbounded loop.
  }
  Result finalDraft=revision==null?first:revision;
  List<String> limitations=new ArrayList<>();limitations.add("Citation matching is not semantic proof or exhaustive claim detection; applicant factual review remains required");
  if(request.styleReferences().isEmpty())limitations.add("No explicitly selected eligible writing-style source was available; applicant preferences only");
  if(policy==WritingContent.AiPolicy.AI_POLICY_UNKNOWN)limitations.add("Employer AI policy is not explicit; generation does not establish provider permission");
  boolean recommended=facts.passed()&&!critic.revisionRecommended()&&critic.criticFindings().isEmpty();
  var outcome=Map.of("firstDraft",first,"critic",critic,"revision",revision==null?Map.of():revision,"factuality",facts,"automaticRevision",revised,"recommended",recommended,"limitations",limitations);
  Long run=jdbc.queryForObject("INSERT INTO writing_intelligence_runs(application_id,capability,provider,model,status,evidence_packet_json,outcome_json) VALUES (?,?,?,?,?,?,?) RETURNING id",Long.class,app,capability.name(),provider.id(),provider.model(),recommended?"DRAFT_REQUIRES_USER_REVIEW":"FACTUALITY_REVIEW_REQUIRED",json.writeValueAsString(request),json.writeValueAsString(outcome));
  return new Draft(run,finalDraft.text(),provider.id(),provider.model(),request,first,critic,revision,facts,revised,recommended,policy.name(),List.copyOf(limitations));
 }
}

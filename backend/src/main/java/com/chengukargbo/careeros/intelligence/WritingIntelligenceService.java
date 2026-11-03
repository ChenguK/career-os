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
 private com.chengukargbo.careeros.preparation.PreparationAuthorityService authority;
 @org.springframework.beans.factory.annotation.Autowired public void authority(com.chengukargbo.careeros.preparation.PreparationAuthorityService value){authority=value;}
 private Result infer(Long app,UUID invocation,String purpose,WritingIntelligenceProvider provider,Request request){if(authority!=null)authority.requireEligible(app);try{Result output=provider.generate(request);if(steps!=null)steps.record(app,invocation,purpose,provider,request,output,"GENERATED_REQUIRES_VALIDATION");return output;}catch(Failure failure){if(steps!=null){if(failure.diagnostics()!=null)steps.recordFailure(app,invocation,purpose,provider,request,failure);else steps.record(app,invocation,purpose,provider,request,null,failure.code());}throw failure;}}
 public Map<String,Object> requestMetadata(Request request){return provider().requestMetadata(request);}
 public record Draft(Long runId,String text,String provider,String model,Request evidencePacket,
   Result firstDraft,Result critic,Result revision,WritingEvidenceVerifier.Outcome factuality,
   boolean automaticRevision,boolean recommended,String policy,List<String> limitations) {}
 private final List<WritingIntelligenceProvider> providers;private final String configured;
 private final ApplicationGenerationContextService contexts;private final ApplicantKnowledgeService knowledge;
 private final WritingStyleService styles;private final WritingEvidenceVerifier verifier;private final JdbcTemplate jdbc;private final ObjectMapper json;
 public WritingIntelligenceService(List<WritingIntelligenceProvider> providers,@Value("${careeros.intelligence.provider:DISABLED}") String configured,ApplicationGenerationContextService contexts,ApplicantKnowledgeService knowledge,WritingStyleService styles,WritingEvidenceVerifier verifier,JdbcTemplate jdbc,ObjectMapper json){this.providers=providers;this.configured=configured;this.contexts=contexts;this.knowledge=knowledge;this.styles=styles;this.verifier=verifier;this.jdbc=jdbc;this.json=json;}
 public boolean available(){return providers.stream().anyMatch(p->p.id().equalsIgnoreCase(configured)&&p.available());}
 public Map<String,Object> progress(Long app){return steps==null?Map.of("state","NONE"):steps.progress(app);}
 public Map<String,Object> status(){var selected=providers.stream().filter(p->p.id().equalsIgnoreCase(configured)).findFirst();return Map.of("available",available(),"provider",configured,"model",selected.map(WritingIntelligenceProvider::model).orElse(""),"externalInference",true,"disclosure","Selected applicant and job evidence is sent to the configured inference provider. No credential or provider-browser session data is included.");}
 private WritingIntelligenceProvider provider(){return providers.stream().filter(p->p.id().equalsIgnoreCase(configured)).findFirst().filter(WritingIntelligenceProvider::available).orElseThrow(()->new Failure("PROVIDER_UNAVAILABLE","Assisted generation is unavailable for the configured provider. Retry after configuration, explicitly choose a basic draft, or write your own."));}
 public Draft coverLetter(Long app,String instruction,String style){return write(app,instruction,"DOCUMENT",Capability.COVER_LETTER_WRITER,style,null);}
 public Draft freshCoverLetter(Long app,String instruction,String style){return write(app,instruction,"DOCUMENT",Capability.COVER_LETTER_WRITER,style,null,true);}
 public Draft answer(Long app,Long questionId,String style){
  var rows=jdbc.queryForList("SELECT question_text,answer_type,approved_answer,external_question_key FROM application_questions WHERE id=? AND application_id=?",questionId,app);
  if(rows.size()!=1)throw new Failure("QUESTION_UNAVAILABLE","The employer question is unavailable");
  var q=rows.getFirst();String original=(String)q.get("approved_answer");
  if(authority!=null&&authority.staleExperienceAnswer(app,(String)q.get("external_question_key"),(String)q.get("question_text"),original))original=null;
  return write(app,(String)q.get("question_text"),(String)q.get("answer_type"),Capability.ANSWER_WRITER,style,original);
 }
 private synchronized Draft write(Long app,String question,String type,Capability capability,String style,String original){
  return write(app,question,type,capability,style,original,false);
 }
 private synchronized Draft write(Long app,String question,String type,Capability capability,String style,String original,boolean fresh){
  if(authority!=null)authority.requireEligible(app);
  var policy=new WritingInstructionClassifier().classify(question).policy();
  if(policy==WritingContent.AiPolicy.AI_PROHIBITED)throw new Failure("AI_PROHIBITED","Employer requires personally authored writing. Use verified facts and structural coaching; CareerOS will not generate the response.");
  var saved=steps==null||fresh?null:steps.pending(app,capability);
  if(saved!=null){var current=evidenceRequest(app,question,type,capability,style,original);if(!Objects.equals(saved.request().evidence(),current.evidence())||!Objects.equals(saved.request().preferences(),current.preferences())||!Objects.equals(saved.request().styleReferences(),current.styleReferences()))throw new Failure("WRITING_EVIDENCE_CHANGED","The saved draft used earlier evidence. You can still review it in Writing History. Start a new draft explicitly to use the current facts; no inference was requested.");if(!saved.request().question().equals(question))throw new Failure("WRITING_CONTEXT_CHANGED","Saved writing belongs to a different request; review the saved progress before starting another invocation");var selected=provider();if(!selected.id().equals(saved.provider())||!selected.model().equals(saved.model()))throw new Failure("WRITING_PROVIDER_CHANGED","Resume requires the original writing provider and model");return finish(app,saved.invocation(),selected,saved.request(),saved.first(),saved.critic(),saved.revision(),policy);}
  Request request=evidenceRequest(app,question,type,capability,style,original);
  var provider=provider();UUID invocation=UUID.randomUUID();Result first=infer(app,invocation,"FIRST_DRAFT",provider,request);
  return finish(app,invocation,provider,request,first,null,null,policy);
 }
 /** Shared normal context acquisition; preparation and suggestions do not invent or inject context. */
 public Request evidenceRequest(Long app,String question,String type,Capability capability,String style,String original){
  var context=contexts.build(app,null,question);List<Evidence> evidence=new ArrayList<>();
  var resume=context.resume();
  if(resume.summary()!=null&&!resume.summary().isBlank())evidence.add(new Evidence("RESUME:"+context.resumeMaterialId()+":SUMMARY","APPLICANT_SUMMARY",resume.summary()));
  for(int i=0;i<resume.employment().size();i++){var v=resume.employment().get(i);evidence.add(new Evidence("RESUME:"+context.resumeMaterialId()+":EMPLOYMENT:"+i,"APPLICANT_EMPLOYMENT",json.writeValueAsString(v)));}
  for(int i=0;i<resume.projects().size();i++)evidence.add(new Evidence("RESUME:"+context.resumeMaterialId()+":PROJECT:"+i,"APPLICANT_PROJECT",json.writeValueAsString(resume.projects().get(i))));
  evidence.add(new Evidence("RESUME:"+context.resumeMaterialId()+":SKILLS","APPLICANT_SKILLS",json.writeValueAsString(resume.skills())));
  evidence.add(new Evidence("JOB:"+context.jobContextFingerprint(),"AUTHORITATIVE_JOB_CONTEXT",json.writeValueAsString(context.jobContext())));
  var topics=new LinkedHashSet<>(context.jobContext().technologies());
  com.chengukargbo.careeros.preparation.ExperienceQuestion.parse(question,com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT).ifPresent(q->topics.add(com.chengukargbo.careeros.preparation.ExperienceQuestion.topicKey(q.topic())));
  Set<Long> includedKnowledge=new HashSet<>();
  for(String topic:topics)for(var v:knowledge.approvedFor(topic)){
   if(!includedKnowledge.add(v.id()))continue;
   if(v.meaning().experience()==null)evidence.add(new Evidence("KNOWLEDGE:"+v.id(),"APPLICANT_APPROVED_KNOWLEDGE",v.originalLanguage()));
   var experience=v.meaning().experience();
   if(experience!=null&&"APPLICANT_CONFIRMED".equals(experience.verificationStatus())&&"GLOBAL".equals(experience.scope())){
    String duration=experience.duration().stripTrailingZeros().toPlainString()+" "+experience.unit().toLowerCase(java.util.Locale.ROOT)+" of "+experience.context().name().toLowerCase(java.util.Locale.ROOT).replace('_',' ')+" experience with "+v.topic();
    evidence.add(new Evidence("KNOWLEDGE:"+v.id()+":VERIFIED_DURATION",experience.professional()?"APPLICANT_PROFESSIONAL_DURATION":"APPLICANT_EXPERIENCE_DURATION",duration));
    if(experience.workDescription()!=null&&!experience.workDescription().isBlank())evidence.add(new Evidence("KNOWLEDGE:"+v.id()+":WORK","APPLICANT_CONFIRMED_CONTEXT",experience.workDescription()));
   }
   if(v.meaning().experience()==null&&v.meaning().professionalDuration()!=null&&!v.meaning().professionalDuration().isBlank())evidence.add(new Evidence("KNOWLEDGE:"+v.id()+":PROFESSIONAL","APPLICANT_PROFESSIONAL_DURATION",v.meaning().professionalDuration()));
  }
  if(original!=null&&!original.isBlank())evidence.add(new Evidence("APPLICATION:"+app+":CURRENT_ANSWER","APPLICANT_APPROVED_APPLICATION_ANSWER",original));
  return new Request(capability,question,type,List.copyOf(evidence),styles.selected(style),context.coverLetterInstructions(),null,List.of());
 }
 /** Read-only reuse of an already grounded draft for the exact current evidence packet. */
 public Optional<String> savedClarifiedAnswer(Long app,String question,List<Evidence> evidence,String instructions){
  Request current=new Request(Capability.ANSWER_WRITER,question,"TEXT",List.copyOf(evidence),List.of(),instructions,null,List.of());
  for(var row:jdbc.queryForList("select evidence_packet_json,outcome_json from writing_intelligence_runs where application_id=? and capability='ANSWER_WRITER' and status='DRAFT_REQUIRES_USER_REVIEW' order by id desc limit 20",app)){
   var saved=json.readValue((String)row.get("evidence_packet_json"),Request.class);if(!saved.equals(current))continue;
   var outcome=json.readTree((String)row.get("outcome_json"));var revision=outcome.path("revision");return Optional.ofNullable((revision.has("text")?revision:outcome.path("firstDraft")).path("text").asText(null));
  }
  return Optional.empty();
 }
 public Draft clarifiedAnswer(Long app,String question,String controlType,List<Evidence> evidence,String instructions){return clarifiedAnswer(app,question,controlType,evidence,instructions,false);}
 public Draft freshClarifiedAnswer(Long app,String question,String controlType,List<Evidence> evidence,String instructions){return clarifiedAnswer(app,question,controlType,evidence,instructions,true);}
 private Draft clarifiedAnswer(Long app,String question,String controlType,List<Evidence> evidence,String instructions,boolean fresh){
  if(authority!=null)authority.requireEligible(app);
  var policy=new WritingInstructionClassifier().classify(question+" "+Objects.toString(instructions,"")).policy();
  if(policy==WritingContent.AiPolicy.AI_PROHIBITED)throw new Failure("AI_PROHIBITED","Write this answer yourself; the employer requires human-authored writing.");
  if(!"TEXT".equals(controlType)||evidence.isEmpty()||evidence.size()>20)throw new Failure("INTELLIGENCE_CAPABILITY_UNSUPPORTED","This control requires a factual value, not generated prose.");
  Request request=new Request(Capability.ANSWER_WRITER,question,controlType,List.copyOf(evidence),List.of(),instructions,null,List.of());
  var selected=provider();
  var saved=steps==null||fresh?null:steps.pendingAnswer(app,question);
  if(saved!=null){
   if(!request.equals(saved.request())||!selected.id().equals(saved.provider())||!selected.model().equals(saved.model()))throw new Failure("WRITING_CONTEXT_CHANGED","An unfinished draft belongs to earlier evidence or another question. Review saved writing progress before starting another request.");
   return finish(app,saved.invocation(),selected,request,saved.first(),saved.critic(),saved.revision(),policy);
  }
  UUID invocation=UUID.randomUUID();
  return finish(app,invocation,selected,request,infer(app,invocation,"FIRST_DRAFT",selected,request),null,null,policy);
 }
 /** Keeps the original model output/factuality and records the additional answer-format verdict. */
 public void clarifiedValidation(Long app,Draft draft,String category){
  var rows=jdbc.queryForList("select outcome_json from writing_intelligence_runs where id=? and application_id=?",draft.runId(),app);if(rows.size()!=1)throw new Failure("INTELLIGENCE_PERSISTENCE_FAILED","Writing validation could not be saved.");
  var outcome=json.readValue((String)rows.getFirst().get("outcome_json"),Map.class);outcome.put("answerValidation",Map.of("passed",category.equals("ACCEPTED"),"category",category));
  jdbc.update("update writing_intelligence_runs set outcome_json=?,status=? where id=? and application_id=?",json.writeValueAsString(outcome),category.equals("ACCEPTED")?"DRAFT_REQUIRES_USER_REVIEW":"FACTUALITY_REVIEW_REQUIRED",draft.runId(),app);
 }
 public Result suggest(Long app,UUID invocation,Request request){return infer(app,invocation,"SEMANTIC_SUGGESTIONS",provider(),request);}
 private Draft finish(Long app,UUID invocation,WritingIntelligenceProvider provider,Request request,Result first,Result savedCritic,Result savedRevision,WritingContent.AiPolicy policy){
  var facts=verifier.verify(request,first);String question=request.question(),type=request.controlType();Capability capability=request.capability();
  Request critique=new Request(Capability.WRITING_CRITIC,question,type,request.evidence(),request.styleReferences(),request.preferences(),first.text(),facts.findings());
  Result critic=savedCritic==null?infer(app,invocation,"FIRST_CRITIC",provider,critique):savedCritic,revision=savedRevision;boolean revised=savedRevision!=null;
  if(!first.text().equals(critic.text()))throw new Failure("INTELLIGENCE_CRITIC_INVALID","The critic changed the preserved draft instead of reviewing it. Saved outputs remain available; no revision was attempted.");
  List<String> flags=new ArrayList<>(facts.findings());flags.addAll(critic.criticFindings());
  if(!facts.passed()||critic.revisionRecommended()){
   if(revision==null)revision=infer(app,invocation,"SINGLE_REVISION",provider,new Request(capability,question,type,request.evidence(),request.styleReferences(),request.preferences(),first.text(),List.copyOf(flags)));revised=true;facts=verifier.verify(request,revision);
   // One revision only. Remaining critic concerns stay visible, not recursively re-evaluated.
  }
  Result finalDraft=revision==null?first:revision;
  List<String> limitations=new ArrayList<>();limitations.add("Citation matching is not semantic proof or exhaustive claim detection; applicant factual review remains required");
  if(revised)limitations.add("Critic findings describe the first draft. The single revision received deterministic validation only; no second critic or recursive revision was requested");
  if(request.styleReferences().isEmpty())limitations.add("No explicitly selected eligible writing-style source was available; applicant preferences only");
  if(policy==WritingContent.AiPolicy.AI_POLICY_UNKNOWN)limitations.add("Employer AI policy is not explicit; generation does not establish provider permission");
  boolean recommended=facts.passed()&&!critic.revisionRecommended()&&critic.criticFindings().isEmpty();
  var outcome=Map.of("firstDraft",first,"critic",critic,"revision",revision==null?Map.of():revision,"factuality",facts,"automaticRevision",revised,"recommended",recommended,"limitations",limitations);
  Long run=jdbc.queryForObject("INSERT INTO writing_intelligence_runs(application_id,capability,provider,model,status,evidence_packet_json,outcome_json) VALUES (?,?,?,?,?,?,?) RETURNING id",Long.class,app,capability.name(),provider.id(),provider.model(),recommended?"DRAFT_REQUIRES_USER_REVIEW":"FACTUALITY_REVIEW_REQUIRED",json.writeValueAsString(request),json.writeValueAsString(outcome));
  if(steps!=null){Runnable complete=()->steps.record(app,invocation,"READY_FOR_USER_REVIEW",provider,request,finalDraft,"READY_FOR_USER_REVIEW");if(org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive())org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization(){@Override public void afterCommit(){complete.run();}});else complete.run();}
  return new Draft(run,finalDraft.text(),provider.id(),provider.model(),request,first,critic,revision,facts,revised,recommended,policy.name(),List.copyOf(limitations));
 }
}

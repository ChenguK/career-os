package com.chengukargbo.careeros.intelligence;
import java.util.*;import java.nio.charset.StandardCharsets;import java.security.MessageDigest;
import org.springframework.stereotype.Service;import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;import tools.jackson.databind.ObjectMapper;
@Service
public class WritingIntelligenceStepService {
 private final JdbcTemplate jdbc;private final ObjectMapper json;
 public WritingIntelligenceStepService(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
 public record Saved(UUID invocation,String provider,String model,WritingIntelligenceProvider.Request request,WritingIntelligenceProvider.Result first,WritingIntelligenceProvider.Result critic,WritingIntelligenceProvider.Result revision) {}
 public enum Stage { DRAFT_GENERATED, CRITIC_PENDING, CRITIC_COMPLETED, REVISION_PENDING, REVISION_COMPLETED, READY_FOR_USER_REVIEW }
 public Saved pending(Long app,WritingIntelligenceProvider.Capability capability){
  var rows=jdbc.queryForList("SELECT s.* FROM writing_intelligence_steps s WHERE application_id=? AND purpose='FIRST_DRAFT' AND output_json IS NOT NULL AND NOT EXISTS (SELECT 1 FROM writing_intelligence_steps done WHERE done.invocation_id=s.invocation_id AND done.purpose='READY_FOR_USER_REVIEW') ORDER BY id DESC",app);
  for(var row:rows){var request=json.readValue((String)row.get("request_json"),WritingIntelligenceProvider.Request.class);if(request.capability()!=capability)continue;UUID invocation=(UUID)row.get("invocation_id");return new Saved(invocation,(String)row.get("provider"),(String)row.get("model"),request,json.readValue((String)row.get("output_json"),WritingIntelligenceProvider.Result.class),completed(invocation,"FIRST_CRITIC"),completed(invocation,"SINGLE_REVISION"));}return null;
 }
 /** A completed newer answer must not resurrect an older interrupted attempt. */
 public Saved pendingAnswer(Long app,String question){
  var rows=jdbc.queryForList("select * from writing_intelligence_steps where application_id=? and purpose='FIRST_DRAFT' and request_json::jsonb->>'capability'='ANSWER_WRITER' and request_json::jsonb->>'question'=? order by id desc limit 1",app,question);
  if(rows.isEmpty()||rows.getFirst().get("output_json")==null)return null;var row=rows.getFirst();UUID invocation=(UUID)row.get("invocation_id");
  if(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from writing_intelligence_steps where invocation_id=? and purpose='READY_FOR_USER_REVIEW')",Boolean.class,invocation)))return null;
  return new Saved(invocation,(String)row.get("provider"),(String)row.get("model"),json.readValue((String)row.get("request_json"),WritingIntelligenceProvider.Request.class),json.readValue((String)row.get("output_json"),WritingIntelligenceProvider.Result.class),completed(invocation,"FIRST_CRITIC"),completed(invocation,"SINGLE_REVISION"));
 }
 private WritingIntelligenceProvider.Result completed(UUID invocation,String purpose){var rows=jdbc.queryForList("SELECT output_json FROM writing_intelligence_steps WHERE invocation_id=? AND purpose=? AND output_json IS NOT NULL ORDER BY id DESC LIMIT 1",invocation,purpose);return rows.isEmpty()?null:json.readValue((String)rows.getFirst().get("output_json"),WritingIntelligenceProvider.Result.class);}
 public static Stage stage(Saved saved){if(saved.revision()!=null)return Stage.REVISION_COMPLETED;if(saved.critic()==null)return Stage.CRITIC_PENDING;return saved.critic().revisionRecommended()||!new WritingEvidenceVerifier().verify(saved.request(),saved.first()).passed()?Stage.REVISION_PENDING:Stage.CRITIC_COMPLETED;}
 public Map<String,Object> progress(Long app){
  var saved=pending(app,WritingIntelligenceProvider.Capability.COVER_LETTER_WRITER);
  if(saved==null){var ready=jdbc.queryForList("SELECT id FROM writing_intelligence_steps WHERE application_id=? AND purpose='READY_FOR_USER_REVIEW' ORDER BY id DESC LIMIT 1",app);return Map.of("state",ready.isEmpty()?"NONE":Stage.READY_FOR_USER_REVIEW.name());}
  var last=jdbc.queryForList("SELECT purpose,outcome FROM writing_intelligence_steps WHERE invocation_id=? ORDER BY id DESC LIMIT 1",saved.invocation()).getFirst();
  Map<String,Object> result=new LinkedHashMap<>();result.put("state",stage(saved).name());result.put("invocationId",saved.invocation());result.put("provider",saved.provider());result.put("model",saved.model());result.put("firstDraft",saved.first());result.put("critic",saved.critic());result.put("revision",saved.revision());result.put("outcome",last.get("outcome"));result.put("paused",!"GENERATED_REQUIRES_VALIDATION".equals(last.get("outcome")));if("INTELLIGENCE_RATE_LIMITED".equals(last.get("outcome")))result.put("message","Your first draft was saved, but the writing service reached its rate limit during review. No automatic retry was made. Review the saved draft or resume later.");return result;
 }
 @Transactional(propagation=Propagation.REQUIRES_NEW)
 public void record(Long app,UUID invocation,String purpose,WritingIntelligenceProvider provider,WritingIntelligenceProvider.Request request,WritingIntelligenceProvider.Result output,String outcome){insert(app,invocation,purpose,provider,request,output,outcome,null);}
 @Transactional(propagation=Propagation.REQUIRES_NEW)
 public void recordFailure(Long app,UUID invocation,String purpose,WritingIntelligenceProvider provider,WritingIntelligenceProvider.Request request,WritingIntelligenceProvider.Failure failure){insert(app,invocation,purpose,provider,request,null,failure.code(),failure.diagnostics());}
 private void insert(Long app,UUID invocation,String purpose,WritingIntelligenceProvider provider,WritingIntelligenceProvider.Request request,WritingIntelligenceProvider.Result output,String outcome,ProviderFailureDiagnostics diagnostic){String packet=json.writeValueAsString(request);try{String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(packet.getBytes(StandardCharsets.UTF_8)));Map<String,Object> metadata;try{metadata=provider.requestMetadata(request);}catch(Exception local){metadata=Map.of("metadataUnavailable",true);}jdbc.update("INSERT INTO writing_intelligence_steps(application_id,invocation_id,purpose,provider,model,evidence_fingerprint,request_json,output_json,outcome,failure_diagnostics_json,provider_request_metadata_json) VALUES (?,?,?,?,?,?,?,?,?,?,?)",app,invocation,purpose,provider.id(),provider.model(),digest,packet,output==null?null:json.writeValueAsString(output),outcome,diagnostic==null?null:json.writeValueAsString(diagnostic),metadata==null?null:json.writeValueAsString(metadata));}catch(Exception e){throw new WritingIntelligenceProvider.Failure("INTELLIGENCE_PERSISTENCE_FAILED","Writing provenance could not be preserved safely");}}
}

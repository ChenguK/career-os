package com.chengukargbo.careeros.writing;

import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.intelligence.*;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

/** Explicit inference only. Writes proposals and audit evidence, never writing or authority. */
@Service
public class SemanticWritingReviewService {
 public record Generate(Long revisionId,boolean confirmInference,boolean retry){}
 public record Proposal(String category,String original,String replacement,String reason,List<String> evidenceIds,List<Claim> claims){}
 private final WritingWorkspaceService workspaces;private final WritingReviewService reviews;
 private final WritingIntelligenceService intelligence;private final WritingEvidenceVerifier verifier;
 private final JdbcTemplate jdbc;private final ObjectMapper json;
 private com.chengukargbo.careeros.intelligence.CurrentClaimValidator currentValidator;
 @org.springframework.beans.factory.annotation.Autowired public void setCurrentValidator(com.chengukargbo.careeros.intelligence.CurrentClaimValidator value){currentValidator=value;}
 public SemanticWritingReviewService(WritingWorkspaceService workspaces,WritingReviewService reviews,WritingIntelligenceService intelligence,WritingEvidenceVerifier verifier,JdbcTemplate jdbc,ObjectMapper json){this.workspaces=workspaces;this.reviews=reviews;this.intelligence=intelligence;this.verifier=verifier;this.jdbc=jdbc;this.json=json;}
 public List<Map<String,Object>> status(Long app,Long content){var workspace=workspaces.get(app,content);return jdbc.queryForList("SELECT r.id,r.status,r.detail,r.created_at,(SELECT output_json FROM writing_intelligence_steps s WHERE s.invocation_id=r.invocation_id AND s.purpose='SEMANTIC_SUGGESTIONS' ORDER BY id DESC LIMIT 1) saved_output FROM writing_semantic_requests r WHERE r.writing_revision_id=? ORDER BY r.id DESC",workspace.revisionId());}
 public synchronized List<WritingReviewService.Suggestion> generate(Long app,Long content,Generate command){
  var workspace=workspaces.get(app,content);
  if(!Objects.equals(workspace.revisionId(),command.revisionId()))throw new Failure("STALE_REVISION","The writing revision changed. Review the current writing before requesting suggestions.");
  if(!command.confirmInference())throw new Failure("CONFIRM_INFERENCE","Explicitly confirm sending selected writing and evidence to the configured assistant.");
  if("AI_PROHIBITED".equals(workspace.aiPolicy()))throw new Failure("AI_PROHIBITED","Employer requires personally authored writing; semantic rewrites are unavailable.");
  var base=intelligence.evidenceRequest(app,workspace.employerInstruction(),"PASSAGE_SUGGESTIONS",Capability.SEMANTIC_WRITING_IMPROVEMENTS,null,null);
  var findings=new ArrayList<String>();workspace.checks().forEach(c->findings.add(c.key()+": "+c.message()));
  findings.add("Independently evaluate resume quotation/copying, naturalness, conversational structure, evidence-to-job relevance, technology overlap versus exact match, unsupported claims and Python exposure versus professional duration. Absence of a prior critic finding is not a pass.");
  var request=new Request(base.capability(),base.question(),base.controlType(),base.evidence(),base.styleReferences(),base.preferences(),workspace.content(),List.copyOf(findings));
  var providerStatus=intelligence.status();
  // Hash identities, not unordered status-map serialization or transient availability/disclosure.
  String packet=json.writeValueAsString(request),fingerprint=digest(packet+"\n"+providerStatus.get("provider")+"\n"+providerStatus.get("model"));
  var existing=jdbc.queryForList("SELECT id,status FROM writing_semantic_requests WHERE writing_revision_id=? AND fingerprint=?",workspace.revisionId(),fingerprint);
  Long attempt;UUID invocation=UUID.randomUUID();
  if(!existing.isEmpty()){
   String state=(String)existing.getFirst().get("status");
   if(Set.of("COMPLETED","PARTIAL").contains(state))return reviews.get(app,content);
   if(!command.retry())throw new Failure("EXPLICIT_RETRY_REQUIRED","The previous suggestion request did not complete. Saved results are preserved; explicitly retry when ready.");
   attempt=((Number)existing.getFirst().get("id")).longValue();int claimed=jdbc.update("UPDATE writing_semantic_requests SET status='GENERATING',invocation_id=?,detail=NULL,created_at=now() WHERE id=? AND (status<>'GENERATING' OR created_at<now()-interval '2 minutes')",invocation,attempt);if(claimed!=1)throw new Failure("SUGGESTIONS_IN_PROGRESS","A suggestion request is still running. No second inference was started.");
  }else attempt=jdbc.queryForObject("INSERT INTO writing_semantic_requests(writing_revision_id,fingerprint,invocation_id,request_json,status) VALUES (?,?,?,?,'GENERATING') RETURNING id",Long.class,workspace.revisionId(),fingerprint,invocation,packet);
  try{
   var result=intelligence.suggest(app,invocation,request);
   var proposals=json.readValue(result.text(),Proposal[].class);
   if(proposals.length>8)throw new Failure("INVALID_SUGGESTIONS","The assistant exceeded the bounded suggestion limit. Original writing is unchanged.");
   List<int[]> accepted=new ArrayList<>();List<String> rejected=new ArrayList<>();
   for(var proposal:proposals){
    try{
     int start=validate(workspace.content(),proposal,base.evidence(),accepted);int end=start+proposal.original().length();
     var validation=verifier.verify(request,new Result(proposal.replacement(),proposal.reason(),proposal.evidenceIds(),proposal.claims(),List.of(),false));
     if(currentValidator!=null){for(var claim:proposal.claims()){var source=request.evidence().stream().filter(e->e.id().equals(claim.evidenceId())).findFirst().orElse(null);var assessed=currentValidator.assess(claim.text(),source,request.evidence());if(assessed.status()!=com.chengukargbo.careeros.intelligence.CurrentClaimValidator.Status.SUPPORTED)throw new IllegalArgumentException(assessed.explanation());}}else if(validation.claims().stream().anyMatch(c->c.status()==WritingEvidenceVerifier.ClaimStatus.CLAIM_REFERENCE_INVALID||c.status()==WritingEvidenceVerifier.ClaimStatus.CLAIM_UNSUPPORTED))throw new IllegalArgumentException("Invalid or unsupported factual reference");
     if(validation.findings().stream().anyMatch(f->f.startsWith("Professional duration")))throw new IllegalArgumentException("Professional duration lacks separate evidence");
     if(validation.claims().stream().anyMatch(c->c.status()==WritingEvidenceVerifier.ClaimStatus.CLAIM_UNSUPPORTED))throw new IllegalArgumentException("Unsupported quantitative applicant claim");
     String key="SEMANTIC_"+digest(proposal.category()+proposal.original()).substring(0,24);
     jdbc.update("INSERT INTO writing_review_suggestions(writing_revision_id,rule_key,start_offset,end_offset,original_text,proposed_text,reason,checker,suggestion_type,provider,model,evidence_json,validation_json,category) VALUES (?,?,?,?,?,?,?,'WRITING_ASSISTANT','SEMANTIC',?,?,?,?,?) ON CONFLICT DO NOTHING",workspace.revisionId(),key,start,end,proposal.original(),proposal.replacement(),proposal.reason(),intelligence.status().get("provider"),intelligence.status().get("model"),json.writeValueAsString(Map.of("request",request,"proposal",proposal,"invocationId",invocation)),json.writeValueAsString(validation),proposal.category());
     accepted.add(new int[]{start,end});
    }catch(IllegalArgumentException invalid){rejected.add(proposal.category()+": "+invalid.getMessage());}
   }
   jdbc.update("UPDATE writing_semantic_requests SET status=?,detail=? WHERE id=?",rejected.isEmpty()?"COMPLETED":"PARTIAL",json.writeValueAsString(rejected),attempt);
   return reviews.get(app,content); // Newer revisions never receive old actionable suggestions.
  }catch(Exception failure){jdbc.update("UPDATE writing_semantic_requests SET status='FAILED',detail=? WHERE id=?",failure instanceof Failure f?f.code():"INVALID_SUGGESTIONS",attempt);if(failure instanceof Failure safe)throw safe;throw new Failure("INVALID_SUGGESTIONS","The assistant did not return usable passage suggestions. Existing writing and completed proposals are preserved. No retry was performed.");}
 }
 static int validate(String text,Proposal p,List<Evidence> evidence,List<int[]> used){
  if(p.category()==null||p.category().isBlank()||p.original()==null||p.original().isBlank()||p.replacement()==null||p.replacement().isBlank()||p.reason()==null||p.reason().isBlank()||p.evidenceIds()==null||p.claims()==null)throw new IllegalArgumentException("Incomplete proposal");
  int start=text.indexOf(p.original());if(start<0||text.indexOf(p.original(),start+1)>=0)throw new IllegalArgumentException("Original passage is absent or ambiguous");
  int end=start+p.original().length();if(used.stream().anyMatch(s->start<s[1]&&end>s[0]))throw new IllegalArgumentException("Conflicting passage spans");
  if(p.original().equals(p.replacement()))throw new IllegalArgumentException("No meaningful change");
  if(p.evidenceIds().stream().anyMatch(id->evidence.stream().noneMatch(e->e.id().equals(id))))throw new IllegalArgumentException("Unknown evidence");
  if(p.replacement().matches("(?is).*\\bexact stack\\b.*"))throw new IllegalArgumentException("Exact stack claim requires a separate comprehensive technology-match proof");
  return start;
 }
 private static String digest(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}

package com.chengukargbo.careeros.writing;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.intelligence.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

/** A focused view into the existing versioned workspace, not a second editor. */
@Service
public class WritingPassageService {
 public record Edit(Long revisionId,String passage,String replacement){}
 public record Facts(List<String> facts,List<String> guidance){}
 private final WritingWorkspaceService workspaces;private final CurrentWritingEvidenceService current;
 private final WritingIntelligenceService intelligence;private final CompositeWritingEvidenceValidator validator;
 private final JdbcTemplate jdbc;private final ObjectMapper json;
 public WritingPassageService(WritingWorkspaceService w,CurrentWritingEvidenceService c,WritingIntelligenceService i,CompositeWritingEvidenceValidator v,JdbcTemplate j,ObjectMapper o){workspaces=w;current=c;intelligence=i;validator=v;jdbc=j;json=o;}
 private List<Evidence> evidence(Long app,Long content,String passage){
  var workspace=workspaces.get(app,content);
  var base=intelligence.evidenceRequest(app,workspace.employerInstruction(),"PASSAGE_SUGGESTIONS",Capability.TARGETED_PASSAGE_REPAIR,null,null);
  return selectedEvidence(workspace,passage,base.evidence(),base.preferences(),json);
 }
 static List<Evidence> selectedEvidence(WritingWorkspaceService.Workspace workspace,String passage,List<Evidence> evidence,String preferences,ObjectMapper json){
  boolean employment=evidence.stream().filter(e->e.kind().equals("APPLICANT_EMPLOYMENT")).anyMatch(e->{try{return WritingReferenceNormalization.contains(passage,json.readTree(e.text()).path("employer").asText());}catch(Exception invalid){return false;}});
  var context=SemanticRepairContext.build(workspace.revisionId(),workspace.content(),preferences,List.of(new CurrentWritingEvidenceService.DraftIssue(passage,employment?"SUPERSEDED":"PARTIALLY_SUPPORTED","Current factual issue")),evidence);
  var request=new Request(Capability.TARGETED_PASSAGE_REPAIR,"Selected passage","PASSAGE_SUGGESTIONS",evidence,List.of(),preferences,passage,List.of("TYPED_REPAIR_CONTEXT: "+json.writeValueAsString(context)));
  return SemanticRepairProviderProjection.project(request,json).packet().evidence();
 }
 public Facts facts(Long app,Long content,String passage){var workspace=workspaces.get(app,content);anchor(workspace.content(),passage);List<String> facts=new ArrayList<>();for(var source:evidence(app,content,passage)){
  if(source.kind().equals("APPLICANT_SUMMARY")){facts.add("Your résumé summary: "+source.text());continue;}
  var tree=json.readTree(source.text());if(source.kind().equals("APPLICANT_PROJECT")){String description=tree.path("description").asText();facts.add(tree.path("name").asText()+": "+(description.toLowerCase(Locale.ROOT).contains("modular full-stack")?"a modular full-stack project.":description));facts.add("Project technologies: "+String.join(", ",values(tree.path("technologies"))));}
  if(source.kind().equals("APPLICANT_EMPLOYMENT"))facts.add(tree.path("employer").asText()+": "+String.join("; ",values(tree.path("responsibilities"))));
  if(source.kind().equals("AUTHORITATIVE_JOB_CONTEXT"))facts.add(tree.path("company").asText()+" is seeking: "+String.join(", ",values(tree.path("technologies")))+". Employer needs are not proof of your experience.");
 }return new Facts(List.copyOf(facts),List.of("These facts do not automatically verify every sentence or relationship built from them.","Compare only technologies supported independently on both sides. Partial overlap is not an exact-stack match.","A technology list does not establish frontend/backend roles, service/database integration, professional duration, or that the project strengthened your broader experience."));}
 private List<String> values(tools.jackson.databind.JsonNode node){List<String> values=new ArrayList<>();for(var n:node)values.add(n.asText());return values;}
 @Transactional public WritingWorkspaceService.Workspace edit(Long app,Long content,Edit edit){
  jdbc.queryForList("SELECT id FROM writing_contents WHERE id=? AND application_id=? FOR UPDATE",content,app);
  var workspace=workspaces.get(app,content);
  if(!Objects.equals(workspace.revisionId(),edit.revisionId()))throw new BusinessValidationException("The revision changed. Your passage edit was not saved; review the newer wording. Your unsaved text is retained.");
  int start=anchor(workspace.content(),edit.passage());
  if(current.get(app,content).draftIssues().stream().noneMatch(i->i.passage().equals(edit.passage())))throw new BusinessValidationException("This passage is no longer an unresolved improvement. Review the current wording.");
  if(edit.replacement()==null||edit.replacement().isBlank())throw new BusinessValidationException("Enter your replacement passage.");
  var sources=evidence(app,content,edit.passage());
  var proposal=new SemanticWritingReviewService.Proposal("APPLICANT_PASSAGE_EDIT",edit.passage(),edit.replacement(),"Applicant's exact passage edit",sources.stream().filter(e->Set.of("APPLICANT_PROJECT","APPLICANT_EMPLOYMENT").contains(e.kind())).map(Evidence::id).toList(),List.of());
  var proof=validator.evaluate(proposal,sources,CurrentWritingEvidenceService.precedingSentence(workspace.content(),edit.passage()));
  var next=workspaces.saveVersioned(app,content,workspace.content().substring(0,start)+edit.replacement()+workspace.content().substring(start+edit.passage().length()),edit.revisionId());
  if(!Objects.equals(next.revisionId(),workspace.revisionId())){
   Long id=jdbc.queryForObject("INSERT INTO writing_review_suggestions(writing_revision_id,rule_key,start_offset,end_offset,original_text,proposed_text,reason,checker,category,validation_json,evidence_json) VALUES (?,?,?,?,?,?,?,'APPLICANT_PASSAGE_EDIT','APPLICANT_PASSAGE_EDIT',?,?) RETURNING id",Long.class,workspace.revisionId(),"MANUAL_"+UUID.randomUUID(),start,start+edit.passage().length(),edit.passage(),edit.replacement(),"Applicant's exact passage edit",json.writeValueAsString(proof),json.writeValueAsString(sources));
   jdbc.update("INSERT INTO writing_review_decisions(suggestion_id,disposition,chosen_text,successor_revision_id) VALUES (?,'EDITED',?,?)",id,edit.replacement(),next.revisionId());
  }
  current.recover(app,content);return next;
 }
 static int anchor(String body,String passage){if(passage==null||passage.isBlank())throw new BusinessValidationException("Select a current passage.");int start=body.indexOf(passage);if(start<0||body.indexOf(passage,start+1)>=0)throw new BusinessValidationException("The passage is absent or ambiguous. Review current wording.");return start;}
}

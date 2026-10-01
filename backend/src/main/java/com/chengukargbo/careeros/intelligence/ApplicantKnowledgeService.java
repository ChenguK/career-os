package com.chengukargbo.careeros.intelligence;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.profile.*;
import tools.jackson.databind.ObjectMapper;

/** Originals and interpretations are separate, append-only, applicant-scoped records. */
@Service
public class ApplicantKnowledgeService {
 public enum Kind { SKILL, CAREER_STORY }
 public enum Disposition { PROPOSED, APPROVED, SKIPPED }
 public record Meaning(String firstUseTimeframe, String approximateDuration,
   String professionalDuration, String frequency, String recency, List<String> usageContexts,
   List<String> supportingProjects, List<String> supportingEmployment, String training,
   List<String> interpretations) {
  public Meaning { usageContexts=copy(usageContexts);supportingProjects=copy(supportingProjects);
   supportingEmployment=copy(supportingEmployment);interpretations=copy(interpretations); }
  private static List<String> copy(List<String> v){return v==null?List.of():List.copyOf(v);}
 }
 public record Input(String topic,Kind kind,String originalLanguage,Meaning meaning,
   Disposition disposition,Long parentRevisionId,Long sourceQuestionId) {}
 public record View(Long id,String topic,String kind,String originalLanguage,Meaning meaning,
   String disposition,Long parentRevisionId,Long sourceApplicationId,Long sourceQuestionId,
   String sourceQuestionText,String sourceExecutableAnswer,String interpretationProvenance) {}
 private final JdbcTemplate jdbc;private final ApplicantProfileRepository profiles;private final ObjectMapper json;
 public ApplicantKnowledgeService(JdbcTemplate jdbc,ApplicantProfileRepository profiles,ObjectMapper json){this.jdbc=jdbc;this.profiles=profiles;this.json=json;}
 private Long profile(){return profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElseThrow(()->new BusinessValidationException("Applicant Profile is required")).getId();}
 @Transactional(readOnly=true) public List<View> history(){return history(profile());}
 private List<View> history(Long profile){return jdbc.query("SELECT * FROM applicant_knowledge_revisions WHERE applicant_profile_id=? ORDER BY id",(r,n)->new View(r.getLong("id"),r.getString("topic"),r.getString("knowledge_kind"),r.getString("original_language"),json.readValue(r.getString("structured_meaning_json"),Meaning.class),r.getString("disposition"),r.getObject("parent_revision_id",Long.class),r.getObject("source_application_id",Long.class),r.getObject("source_question_id",Long.class),r.getString("source_question_text"),r.getString("source_executable_answer"),r.getString("interpretation_provenance")),profile);}
 public List<View> approvedFor(String topic){List<View> all=history();Set<Long> superseded=new HashSet<>();all.forEach(v->{if(v.parentRevisionId()!=null)superseded.add(v.parentRevisionId());});return all.stream().filter(v->v.disposition().equals("APPROVED")&&!superseded.contains(v.id())&&v.topic().equalsIgnoreCase(topic)).toList();}
 @Transactional public View save(Input input){
  if(input==null||input.topic()==null||input.topic().isBlank()||input.topic().length()>200||input.kind()==null||input.disposition()==null)throw new BusinessValidationException("Knowledge topic, kind and disposition are required");
  String original=Objects.requireNonNullElse(input.originalLanguage(),"");
  if(original.length()>20000||input.disposition()!=Disposition.SKIPPED&&original.isBlank())throw new BusinessValidationException("Preserve your original description, or skip this optional question");
  Long profile=profile(),app=null,sourceQuestion=input.sourceQuestionId();String question=null,scalar=null;
  if(input.parentRevisionId()!=null){var prior=history(profile).stream().filter(v->v.id().equals(input.parentRevisionId())).findFirst().orElseThrow(()->new BusinessValidationException("Knowledge source is unavailable"));if(!prior.topic().equalsIgnoreCase(input.topic())||!prior.kind().equals(input.kind().name()))throw new BusinessValidationException("A correction must retain the original topic and kind");if(sourceQuestion!=null&&!Objects.equals(sourceQuestion,prior.sourceQuestionId()))throw new BusinessValidationException("A correction cannot replace its historical employer-question source");sourceQuestion=prior.sourceQuestionId();app=prior.sourceApplicationId();question=prior.sourceQuestionText();scalar=prior.sourceExecutableAnswer();}
  if(sourceQuestion!=null&&input.parentRevisionId()==null){var rows=jdbc.queryForList("SELECT q.application_id,q.question_text,q.approved_answer FROM application_questions q JOIN applications a ON a.id=q.application_id WHERE q.id=? AND q.status='APPROVED'",sourceQuestion);if(rows.size()!=1)throw new BusinessValidationException("An approved application answer is required for retention");var row=rows.getFirst();app=((Number)row.get("application_id")).longValue();question=(String)row.get("question_text");scalar=(String)row.get("approved_answer");}
  Meaning meaning=input.meaning()==null?new Meaning(null,null,null,null,null,null,null,null,null,null):input.meaning();
  Long id=jdbc.queryForObject("INSERT INTO applicant_knowledge_revisions(applicant_profile_id,parent_revision_id,topic,knowledge_kind,original_language,structured_meaning_json,interpretation_provenance,disposition,source_application_id,source_question_id,source_question_text,source_executable_answer) VALUES (?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",Long.class,profile,input.parentRevisionId(),input.topic().trim(),input.kind().name(),original,json.writeValueAsString(meaning),"APPLICANT_SUPPLIED_FIELDS",input.disposition().name(),app,sourceQuestion,question,scalar);
  return history(profile).stream().filter(v->v.id().equals(id)).findFirst().orElseThrow();
 }
}

package com.chengukargbo.careeros.questions;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Historical applicant context is not reusable answer authority or verified employment duration. */
@Service public class QuestionAnswerHistoryService {
 private final JdbcTemplate jdbc;
 public QuestionAnswerHistoryService(JdbcTemplate jdbc){this.jdbc=jdbc;}
 public void capture(ApplicationQuestion question){
  if(question.getId()==null)return;
  String value=question.getApprovedAnswer()!=null?question.getApprovedAnswer():question.getProposedAnswer();
  if(value==null||value.isBlank())return;
  String fingerprint;
  try{fingerprint=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((question.getAnswerType()+"|"+question.getStatus()+"|"+value+(question.getObservedFingerprint()==null?"":"|"+question.getObservedFingerprint())).getBytes(StandardCharsets.UTF_8)));}catch(Exception failure){throw new IllegalStateException(failure);}
  jdbc.update("insert into application_question_answer_history(application_question_id,application_id,question_text,answer_text,answer_type,answer_status,classification,provenance,fingerprint,question_context,observed_fingerprint) values(?,?,?,?,?,?,?,?,?,?,?) on conflict(application_question_id,fingerprint) do nothing",question.getId(),question.getApplication().getId(),question.getQuestionText(),value,question.getAnswerType().name(),question.getStatus().name(),question.getClassification().name(),"Saved application answer context; not independently verified skill duration and not reusable answer authority",fingerprint,new QuestionContextConverter().convertToDatabaseColumn(question.getQuestionContext()),question.getObservedFingerprint());
 }
}

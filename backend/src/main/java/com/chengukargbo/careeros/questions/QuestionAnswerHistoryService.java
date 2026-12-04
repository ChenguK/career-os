package com.chengukargbo.careeros.questions;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Historical applicant context is not reusable answer authority or verified employment duration. */
@Service
public class QuestionAnswerHistoryService {
    private final JdbcTemplate jdbc;

    public QuestionAnswerHistoryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void capture(ApplicationQuestion question) {
        if (question.getId() == null) {
            return;
        }
        String value =
                question.getApprovedAnswer() != null
                        ? question.getApprovedAnswer()
                        : question.getProposedAnswer();
        if (value == null || value.isBlank()) {
            return;
        }
        String fingerprint;
        try {
            fingerprint =
                    HexFormat.of()
                            .formatHex(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(
                                                    (question.getAnswerType()
                                                                    + "|"
                                                                    + question.getStatus()
                                                                    + "|"
                                                                    + value
                                                                    + (question
                                                                                            .getObservedFingerprint()
                                                                                    == null
                                                                            ? ""
                                                                            : "|"
                                                                                    + question
                                                                                            .getObservedFingerprint()))
                                                            .getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
        jdbc.update(
                "insert into application_question_answer_history(application_question_id,application_id,question_text,answer_text,answer_type,answer_status,classification,provenance,fingerprint,question_context,observed_fingerprint) values(?,?,?,?,?,?,?,?,?,?,?) on conflict(application_question_id,fingerprint) do nothing",
                question.getId(),
                question.getApplication().getId(),
                question.getQuestionText(),
                value,
                question.getAnswerType().name(),
                question.getStatus().name(),
                question.getClassification().name(),
                "Saved application answer context; not independently verified skill duration and not reusable answer authority",
                fingerprint,
                new QuestionContextConverter()
                        .convertToDatabaseColumn(question.getQuestionContext()),
                question.getObservedFingerprint());
    }

    /** Additional immutable provenance for an approved answer, including answers needing no human task. */
    public void bindKnowledge(
            Long app,
            String externalId,
            Long revision,
            String questionFingerprint,
            String answerHash) {
        var rows =
                jdbc.queryForList(
                        "select id,question_text,approved_answer,answer_type,classification,question_context,observed_fingerprint from application_questions where application_id=? and external_question_key=? and status='APPROVED'",
                        app,
                        externalId);
        if (rows.size() != 1
                || !java.util.Objects.equals(
                        questionFingerprint, rows.getFirst().get("observed_fingerprint"))
                || !answerHash.equals(
                        com.chengukargbo.careeros.preparation.PreparationAuthorityService
                                .answerHash((String) rows.getFirst().get("approved_answer")))) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "The approved answer changed before its factual provenance could be saved.");
        }
        var q = rows.getFirst();
        var metadata =
                new tools.jackson.databind.ObjectMapper()
                        .writeValueAsString(
                                java.util.Map.of(
                                        "kind",
                                        "APPLICANT_KNOWLEDGE_BINDING",
                                        "knowledgeRevisionId",
                                        revision,
                                        "answerHash",
                                        answerHash,
                                        "questionFingerprint",
                                        questionFingerprint));
        String fingerprint =
                com.chengukargbo.careeros.preparation.PreparationAuthorityService.answerHash(
                        metadata);
        jdbc.update(
                "insert into application_question_answer_history(application_question_id,application_id,question_text,answer_text,answer_type,answer_status,classification,provenance,fingerprint,question_context,observed_fingerprint) values(?,?,?,?,?,'APPROVED',?,?,?,?,?) on conflict(application_question_id,fingerprint) do nothing",
                q.get("id"),
                app,
                q.get("question_text"),
                q.get("approved_answer"),
                q.get("answer_type"),
                q.get("classification"),
                metadata,
                fingerprint,
                q.get("question_context"),
                questionFingerprint);
    }
}

package com.chengukargbo.careeros.questions;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.questions.QuestionEnums.*;

@Service
@Transactional(readOnly = true)
public class ApplicationQuestionPlanSource {
    private final ApplicationQuestionRepository questions;
    public ApplicationQuestionPlanSource(ApplicationQuestionRepository questions) { this.questions = questions; }
    public List<Item> forApplication(Long applicationId) {
        return questions.findByApplicationIdOrderByIdAsc(applicationId).stream().map(Item::from).toList();
    }
    public record Item(String externalId,String canonicalKey,String wording,AnswerType answerType,
        boolean required,Classification classification,Status status,String proposedAnswer,String approvedAnswer,QuestionContext context,String observedFingerprint,String answerVersion,String skippedFingerprint) {
        public Item(String externalId,String canonicalKey,String wording,AnswerType answerType,boolean required,Classification classification,Status status,String proposedAnswer,String approvedAnswer){this(externalId,canonicalKey,wording,answerType,required,classification,status,proposedAnswer,approvedAnswer,null,null,null,null);}
        private static String version(ApplicationQuestion q){try{return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest((q.getId()+"|"+q.getReviewedAt()+"|"+q.getUpdatedAt()+"|"+q.getObservedFingerprint()+"|"+q.getApprovedAnswer()+"|"+q.getReviewSkippedFingerprint()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
        static Item from(ApplicationQuestion q) { return new Item(q.getExternalQuestionKey(),q.getCanonicalQuestionKey(),
            q.getQuestionText(),q.getAnswerType(),q.isRequired(),q.getClassification(),q.getStatus(),q.getProposedAnswer(),q.getApprovedAnswer(),q.getQuestionContext(),q.getObservedFingerprint(),version(q),q.getReviewSkippedFingerprint()); }
    }
}

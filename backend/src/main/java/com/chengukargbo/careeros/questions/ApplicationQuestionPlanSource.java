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
        boolean required,Classification classification,Status status,String proposedAnswer,String approvedAnswer) {
        static Item from(ApplicationQuestion q) { return new Item(q.getExternalQuestionKey(),q.getCanonicalQuestionKey(),
            q.getQuestionText(),q.getAnswerType(),q.isRequired(),q.getClassification(),q.getStatus(),q.getProposedAnswer(),q.getApprovedAnswer()); }
    }
}

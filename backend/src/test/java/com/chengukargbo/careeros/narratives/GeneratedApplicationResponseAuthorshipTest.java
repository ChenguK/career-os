package com.chengukargbo.careeros.narratives;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.narratives.ApplicationWritingSemantics.*;
import com.chengukargbo.careeros.narratives.NarrativeEnums.SemanticCategory;

class GeneratedApplicationResponseAuthorshipTest {
    @Test void explicitUserReplacementEstablishesProvenanceButNotApproval(){
        var value=response(AnswerProvenance.AI_GENERATED,EmployerWritingPolicy.USER_AUTHORED_REQUIRED);
        value.reviseAsUser("The user's exact response");
        assertThat(value.getAnswerProvenance()).isEqualTo(AnswerProvenance.USER_AUTHORED);
        assertThat(value.getResponseReadiness()).isEqualTo(ResponseReadiness.USER_AUTHORED_AWAITING_APPROVAL);
        assertThat(value.getStatus()).isEqualTo(NarrativeEnums.ResponseStatus.REVISED);
        value.approve();
        assertThat(value.getResponseReadiness()).isEqualTo(ResponseReadiness.APPROVED);
    }

    @Test void generatedAndUserAuthoredRemainSeparateConcepts(){
        var value=response(AnswerProvenance.AI_GENERATED,EmployerWritingPolicy.AI_ALLOWED);
        assertThat(value.getQuestionIntent()).isEqualTo(QuestionIntent.EMPLOYER_INTEREST);
        assertThat(value.getAnswerProvenance()).isEqualTo(AnswerProvenance.AI_GENERATED);
        assertThat(value.getResponseReadiness()).isEqualTo(ResponseReadiness.AI_RESPONSE_AWAITING_APPROVAL);
    }

    private GeneratedApplicationResponse response(AnswerProvenance provenance,EmployerWritingPolicy policy){
        return new GeneratedApplicationResponse(mock(Application.class),"id:example","Why do you want to work here?",false,true,
            SemanticCategory.WHY_THIS_COMPANY,.9,"j","r","p","i","Draft",QuestionIntent.EMPLOYER_INTEREST,
            provenance,policy,ResponseReadiness.AI_RESPONSE_AWAITING_APPROVAL,null);
    }
}

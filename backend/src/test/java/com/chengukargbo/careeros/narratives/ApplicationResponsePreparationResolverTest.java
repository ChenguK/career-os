package com.chengukargbo.careeros.narratives;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.narratives.ApplicationWritingSemantics.*;
import com.chengukargbo.careeros.narratives.NarrativeEnums.*;
import com.chengukargbo.careeros.preparation.ObservedQuestion;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

class ApplicationResponsePreparationResolverTest {
    private final GeneratedApplicationResponseRepository repository=mock(GeneratedApplicationResponseRepository.class);
    private final ApplicationResponsePreparationResolver resolver=new ApplicationResponsePreparationResolver(repository);

    @Test void approvedUserAuthoredApplicationResponseResolvesByExactApplicationControlAndQuestionMeaning(){
        var question=question("name:employer_reason","Why do you want to work here?",AnswerType.TEXT);
        when(repository.findByApplicationIdAndExternalControlId(11L,"name:employer_reason")).thenReturn(Optional.of(response(AnswerProvenance.USER_AUTHORED,EmployerWritingPolicy.USER_AUTHORED_REQUIRED,QuestionIntent.EMPLOYER_INTEREST,ResponseStatus.APPROVED,ResponseReadiness.APPROVED,"Why do you want to work here?")));
        var result=resolver.resolve(11L,question);
        assertThat(result.available()).isTrue();
        assertThat(result.provenance()).isEqualTo(AnswerProvenance.USER_AUTHORED);
        assertThat(result.intent()).isEqualTo(QuestionIntent.EMPLOYER_INTEREST);
    }

    @Test void identicalGenericResolutionWorksForSyntheticSecondProviderExternalIdentity(){
        var question=question("synthetic:question:8472","Describe a relevant project",AnswerType.TEXT);
        when(repository.findByApplicationIdAndExternalControlId(12L,"synthetic:question:8472")).thenReturn(Optional.of(response(AnswerProvenance.USER_AUTHORED,EmployerWritingPolicy.UNKNOWN,QuestionIntent.EXPERIENCE_EXAMPLE,ResponseStatus.APPROVED,ResponseReadiness.APPROVED,"Describe a relevant project")));
        assertThat(resolver.resolve(12L,question).available()).isTrue();
    }

    @Test void refusesUnapprovedDriftedUnknownPolicyViolationsAndIncompatibleControls(){
        assertUnavailable(response(AnswerProvenance.USER_AUTHORED,EmployerWritingPolicy.USER_AUTHORED_REQUIRED,QuestionIntent.EMPLOYER_INTEREST,ResponseStatus.DRAFT,ResponseReadiness.USER_AUTHORED_AWAITING_APPROVAL,"Why us?"),question("id:q","Why us?",AnswerType.TEXT),"RESPONSE_NOT_APPROVED");
        assertUnavailable(response(AnswerProvenance.USER_AUTHORED,EmployerWritingPolicy.USER_AUTHORED_REQUIRED,QuestionIntent.EMPLOYER_INTEREST,ResponseStatus.APPROVED,ResponseReadiness.APPROVED,"Why us?"),question("id:q","Why this role?",AnswerType.TEXT),"QUESTION_MEANING_DRIFTED");
        assertUnavailable(response(AnswerProvenance.UNKNOWN,EmployerWritingPolicy.USER_AUTHORED_REQUIRED,QuestionIntent.EMPLOYER_INTEREST,ResponseStatus.APPROVED,ResponseReadiness.APPROVED,"Why us?"),question("id:q","Why us?",AnswerType.TEXT),"WRITING_POLICY_MISMATCH");
        assertUnavailable(response(AnswerProvenance.AI_GENERATED,EmployerWritingPolicy.USER_AUTHORED_REQUIRED,QuestionIntent.EMPLOYER_INTEREST,ResponseStatus.APPROVED,ResponseReadiness.APPROVED,"Why us?"),question("id:q","Why us?",AnswerType.TEXT),"WRITING_POLICY_MISMATCH");
        assertUnavailable(response(AnswerProvenance.USER_AUTHORED,EmployerWritingPolicy.USER_AUTHORED_REQUIRED,QuestionIntent.UNKNOWN,ResponseStatus.APPROVED,ResponseReadiness.APPROVED,"Why us?"),question("id:q","Why us?",AnswerType.TEXT),"UNKNOWN_SEMANTIC_IDENTITY");
        assertUnavailable(response(AnswerProvenance.USER_AUTHORED,EmployerWritingPolicy.USER_AUTHORED_REQUIRED,QuestionIntent.EMPLOYER_INTEREST,ResponseStatus.APPROVED,ResponseReadiness.APPROVED,"Why us?"),question("id:q","Why us?",AnswerType.SINGLE_SELECT),"INCOMPATIBLE_CONTROL_TYPE");
    }

    @Test void exactProviderIdentityIsMandatoryAndAnotherApplicationsResponseIsNotQueriedAsFallback(){
        var result=resolver.resolve(11L,question(null,"Why us?",AnswerType.TEXT));
        assertThat(result.available()).isFalse();
        assertThat(result.reason()).isEqualTo("MISSING_EXACT_PROVIDER_IDENTITY");
        verifyNoInteractions(repository);
        when(repository.findByApplicationIdAndExternalControlId(11L,"id:q")).thenReturn(Optional.empty());
        assertThat(resolver.resolve(11L,question("id:q","Why us?",AnswerType.TEXT)).reason()).isEqualTo("NO_APPLICATION_RESPONSE");
        verify(repository,never()).findByApplicationIdAndExternalControlId(12L,"id:q");
    }

    private void assertUnavailable(GeneratedApplicationResponse response,ObservedQuestion question,String reason){
        reset(repository);when(repository.findByApplicationIdAndExternalControlId(11L,"id:q")).thenReturn(Optional.of(response));
        var result=resolver.resolve(11L,question);assertThat(result.available()).isFalse();assertThat(result.reason()).isEqualTo(reason);
    }
    private ObservedQuestion question(String external,String prompt,AnswerType type){var value=mock(ObservedQuestion.class);when(value.getExternalQuestionId()).thenReturn(external);when(value.getQuestionText()).thenReturn(prompt);when(value.getAnswerType()).thenReturn(type);return value;}
    private GeneratedApplicationResponse response(AnswerProvenance provenance,EmployerWritingPolicy policy,QuestionIntent intent,ResponseStatus status,ResponseReadiness readiness,String prompt){
        var value=new GeneratedApplicationResponse(mock(Application.class),"id:q",prompt,false,false,SemanticCategory.CUSTOM_APPLICATION_RESPONSE,.9,"j".repeat(64),"r".repeat(64),"p".repeat(64),"i".repeat(64),"Exact user response",intent,provenance,policy,readiness,"e".repeat(64));
        if(status==ResponseStatus.APPROVED)value.approve();
        return value;
    }
}

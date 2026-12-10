package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.answers.ApprovedAnswerService;
import com.chengukargbo.careeros.answers.dto.ApprovedAnswerResponse;
import com.chengukargbo.careeros.profile.*;
import com.chengukargbo.careeros.jobs.RemoteType;

class PreparationAuthorityServiceTest {
    @Test void equivalentEligibilityExplanationReusesOnlyExplicitReusableAuthority(){
        var answer=mock(ApprovedAnswerResponse.class);when(answer.canonicalKey()).thenReturn("work_authorization");when(answer.effectiveReusable()).thenReturn(true);when(answer.representativeQuestion()).thenReturn("Are you authorized to work in the United States?");when(answer.resolvedBooleanValue()).thenReturn(true);when(answers.findAll()).thenReturn(List.of(answer));
        String wording="Are you legally authorized to work in the United States? You will be required to provide proof of your identity and employment eligibility if you are hired.";
        assertThat(service.resolve("work_authorization",wording).safeValue()).isEqualTo("Yes");
        assertThat(service.resolve("work_authorization",wording+" Do you certify this answer?").available()).isFalse();
        assertThat(service.resolve("work_authorization",wording.replace("United States","Canada")).available()).isFalse();
        when(answer.effectiveReusable()).thenReturn(false);
        assertThat(service.resolve("work_authorization",wording).available()).isFalse();
    }
    @Test void equivalentEligibilityStillRejectsConflictingReusableFacts(){
        var yes=mock(ApprovedAnswerResponse.class);var no=mock(ApprovedAnswerResponse.class);
        for(var answer:List.of(yes,no)){when(answer.canonicalKey()).thenReturn("work_authorization");when(answer.effectiveReusable()).thenReturn(true);}
        when(yes.representativeQuestion()).thenReturn("Are you authorized to work in the United States?");when(yes.resolvedBooleanValue()).thenReturn(true);
        when(no.representativeQuestion()).thenReturn("Are you legally authorized to work in the United States?");when(no.resolvedBooleanValue()).thenReturn(false);
        when(answers.findAll()).thenReturn(List.of(yes,no));
        assertThat(service.resolve("work_authorization","Are you authorized to work in the United States?").source()).isEqualTo(PreparationAuthorityService.Source.CONFLICTING_VERIFIED_VALUES);
    }
    private final ApplicantProfileRepository profiles=mock(ApplicantProfileRepository.class);private final ApprovedAnswerService answers=mock(ApprovedAnswerService.class);private final PreparationAuthorityService service=new PreparationAuthorityService(profiles,answers);
    @Test void fullNameRequiresBothPartsAndCurrentProfileVerification(){ApplicantProfile profile=profile(" Ada "," Lovelace ");profile.verify();when(profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)).thenReturn(Optional.of(profile));assertThat(service.resolve("full_name")).satisfies(a->{assertThat(a.available()).isTrue();assertThat(a.source()).isEqualTo(PreparationAuthorityService.Source.DERIVED_VERIFIED_VALUE);assertThat(a.safeValue()).isEqualTo("Ada Lovelace");});profile.update("Ada","Lovelace",null,"changed@example.com",null,null,null,null,null,null,null,null,null,RemoteType.UNKNOWN,null,"USD",null,null);assertThat(service.resolve("full_name").available()).isFalse();}
    @Test void missingNamePartIsNeverAuthority(){ApplicantProfile profile=profile("Ada"," ");profile.verify();when(profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)).thenReturn(Optional.of(profile));assertThat(service.resolve("full_name").available()).isFalse();}
    @Test void profileBackedAuthorityTracksVerificationAndRequiredValuesWithoutAnswerCopies(){ApplicantProfile profile=profile("Ada","Lovelace");profile.verify();when(profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)).thenReturn(Optional.of(profile));assertThat(service.resolve("full_name").available()).isTrue();assertThat(service.resolve("email").available()).isTrue();profile.update("Ada","Lovelace",null,"ada@example.com",null,null,null,null,null,null,null,"https://linkedin.example/ada",null,RemoteType.UNKNOWN,null,"USD",null,null);assertThat(service.resolve("full_name").available()).isFalse();profile.verify();profile.update("","Lovelace",null,"ada@example.com",null,null,null,null,null,null,null,"https://linkedin.example/ada",null,RemoteType.UNKNOWN,null,"USD",null,null);profile.verify();assertThat(service.resolve("full_name").available()).isFalse();profile.update("Ada","Lovelace",null,"ada@example.com",null,null,null,null,null,null,null,"https://linkedin.example/ada",null,RemoteType.UNKNOWN,null,"USD",null,null);profile.verify();assertThat(service.resolve("full_name").available()).isTrue();assertThat(service.resolve("email").source()).isEqualTo(PreparationAuthorityService.Source.VERIFIED_APPLICANT_PROFILE);assertThat(service.resolve("linkedin_url").available()).isTrue();}
    @Test void effectiveApprovedAnswerIsUsedWithoutInference(){ApprovedAnswerResponse answer=mock(ApprovedAnswerResponse.class);when(answer.canonicalKey()).thenReturn("years_experience");when(answer.effectiveReusable()).thenReturn(true);when(answer.resolvedTextValue()).thenReturn("8");when(answers.findAll()).thenReturn(List.of(answer));assertThat(service.resolve("years_experience")).satisfies(a->{assertThat(a.available()).isTrue();assertThat(a.source()).isEqualTo(PreparationAuthorityService.Source.APPROVED_ANSWER);assertThat(a.safeValue()).isEqualTo("8");});assertThat(service.resolve("work_authorization").available()).isFalse();}
    @Test void applicationApprovedWritingIsPreservedWithoutLengthTruncation(){String exact="User-authored application response ".repeat(30);assertThat(exact.length()).isGreaterThan(500);assertThat(service.applicationApproved(exact)).satisfies(a->{assertThat(a.available()).isTrue();assertThat(a.source()).isEqualTo(PreparationAuthorityService.Source.APPLICATION_APPROVED_ANSWER);assertThat(a.safeValue()).isEqualTo(exact);});}
    @Test void conflictingVerifiedValuesAreNotSilentlySelected(){var profile=profile("Ada","Lovelace");profile.verify();when(profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)).thenReturn(Optional.of(profile));var conflicting=mock(ApprovedAnswerResponse.class);when(conflicting.canonicalKey()).thenReturn("email");when(conflicting.effectiveReusable()).thenReturn(true);when(conflicting.resolvedTextValue()).thenReturn("other@example.com");when(answers.findAll()).thenReturn(List.of(conflicting));assertThat(service.resolve("email").source()).isEqualTo(PreparationAuthorityService.Source.CONFLICTING_VERIFIED_VALUES);assertThat(service.resolve("email").available()).isFalse();}
    @Test void conditionalReusableAnswersRequireTheSameJurisdictionAndQuestion(){
        var answer=mock(ApprovedAnswerResponse.class);when(answer.canonicalKey()).thenReturn("work_authorization");when(answer.effectiveReusable()).thenReturn(true);when(answer.representativeQuestion()).thenReturn("Are you authorized to work in the United States?");when(answer.resolvedBooleanValue()).thenReturn(true);when(answers.findAll()).thenReturn(List.of(answer));
        assertThat(service.resolve("work_authorization","Are you authorized to work in the United States?").available()).isTrue();
        assertThat(service.resolve("work_authorization","Are you authorized to work in Canada?").available()).isFalse();
        assertThat(service.resolve("work_authorization","Are you authorized to work in the United States without sponsorship?").available()).isFalse();
    }
    @Test void aFuturePlanUsesCurrentProfileWhileAnExistingApprovedValueIsUnchanged(){
        var profile=profile("Ada","Lovelace");profile.verify();when(profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)).thenReturn(Optional.of(profile));var frozen=service.resolve("email");
        profile.update("Ada","Lovelace",null,"new@example.com",null,null,null,null,null,null,null,null,null,RemoteType.UNKNOWN,null,"USD",null,null);profile.verify();
        assertThat(service.resolve("email","Email").safeValue()).isEqualTo("new@example.com");assertThat(frozen.safeValue()).isEqualTo("ada@example.com");
    }
    @Test void genericMotivationAndSensitiveWordingCannotAcquireCrossEmployerAuthority(){
        var answer=mock(ApprovedAnswerResponse.class);when(answer.canonicalKey()).thenReturn("why_company");when(answer.effectiveReusable()).thenReturn(true);when(answer.representativeQuestion()).thenReturn("Why this company?");when(answer.resolvedTextValue()).thenReturn("A different employer's story");when(answers.findAll()).thenReturn(List.of(answer));assertThat(service.resolve("why_company","Why this company?").available()).isFalse();
        when(answer.canonicalKey()).thenReturn("veteran");when(answer.representativeQuestion()).thenReturn("Veteran status");assertThat(service.resolve("veteran","Veteran status").available()).isFalse();
    }
    @Test void explicitlyApprovedExperienceCanSupplyItsExactQuestionIdentityWithoutInferringNumbers(){
        var answer=mock(ApprovedAnswerResponse.class);when(answer.canonicalKey()).thenReturn("react_years");when(answer.effectiveReusable()).thenReturn(true);when(answer.answerType()).thenReturn(com.chengukargbo.careeros.answers.AnswerType.NUMBER);when(answer.representativeQuestion()).thenReturn("How many years of React experience do you have?");when(answer.resolvedNumberValue()).thenReturn(new java.math.BigDecimal("4"));when(answers.findAll()).thenReturn(List.of(answer));
        assertThat(service.conditionalKey(answer.representativeQuestion(),com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.NUMBER)).contains("react_years");assertThat(service.conditionalKey(answer.representativeQuestion(),com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT)).contains("react_years");assertThat(service.conditionalKey("How many years of Python experience do you have?",com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.NUMBER)).isEmpty();
        when(answer.effectiveReusable()).thenReturn(false);assertThat(service.conditionalKey(answer.representativeQuestion(),com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.NUMBER)).isEmpty();
    }
    @Test void anExplicitApplicationDeclarationCannotBeReplacedByAReusableEligibilityFact(){var answer=mock(ApprovedAnswerResponse.class);when(answer.canonicalKey()).thenReturn("work_authorization");when(answer.effectiveReusable()).thenReturn(true);when(answer.representativeQuestion()).thenReturn("Do you attest that you are authorized to work in the United States?");when(answer.resolvedBooleanValue()).thenReturn(true);when(answers.findAll()).thenReturn(List.of(answer));assertThat(service.resolve("work_authorization",answer.representativeQuestion()).available()).isFalse();assertThat(service.applicationApproved("true").available()).isTrue();}
    private ApplicantProfile profile(String first,String last){return new ApplicantProfile(first,last,null,"ada@example.com",null,null,null,null,null,null,null,null,null,RemoteType.UNKNOWN,null,"USD",null,null);}
    @Test void recognizedExperienceGrammarPreservesAnExactLegacyApprovedNumericAnswer(){
        var answer=mock(ApprovedAnswerResponse.class);when(answer.canonicalKey()).thenReturn("javascript_years");when(answer.effectiveReusable()).thenReturn(true);when(answer.answerType()).thenReturn(com.chengukargbo.careeros.answers.AnswerType.NUMBER);when(answer.representativeQuestion()).thenReturn("How many years of professional experience do you have with JavaScript?");when(answer.resolvedNumberValue()).thenReturn(new java.math.BigDecimal("3"));when(answers.findAll()).thenReturn(List.of(answer));
        assertThat(service.resolve("experience_duration",answer.representativeQuestion()).safeValue()).isEqualTo("3");
        assertThat(service.resolve("experience_duration","How many years of professional experience do you have with Python?").available()).isFalse();
    }

}

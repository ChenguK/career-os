package com.chengukargbo.careeros.questions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.applications.ApplicationStatus;
import com.chengukargbo.careeros.jobs.JobOpportunity;
import com.chengukargbo.careeros.jobs.RemoteType;
import com.chengukargbo.careeros.preparation.PreparationAuthorityService;
import com.chengukargbo.careeros.preparation.QuestionMappingEnums.MappingState;
import com.chengukargbo.careeros.preparation.QuestionMappingReadService;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;
import com.chengukargbo.careeros.questions.QuestionEnums.Classification;
import com.chengukargbo.careeros.questions.QuestionEnums.EffectiveReadiness;
import com.chengukargbo.careeros.questions.QuestionEnums.Source;

class ApplicationQuestionEffectiveStateServiceTest {
    private final PreparationAuthorityService authority = mock(PreparationAuthorityService.class);
    private final QuestionMappingReadService mappings = mock(QuestionMappingReadService.class);
    private final ApplicationQuestionEffectiveStateService service =
        new ApplicationQuestionEffectiveStateService(authority, mappings);

    @Test void profileAndDerivedAuthoritiesAreReadyWithoutPersistedAnswers() {
        assertReady("full_name", PreparationAuthorityService.Source.DERIVED_VERIFIED_VALUE);
        assertReady("email", PreparationAuthorityService.Source.VERIFIED_APPLICANT_PROFILE);
        assertReady("linkedin_url", PreparationAuthorityService.Source.VERIFIED_APPLICANT_PROFILE);
    }

    @Test void approvedAnswerAuthorityRemainsDistinct() {
        ApplicationQuestion question = question("years_experience", true);
        when(authority.resolve("years_experience","Sanitized question")).thenReturn(authority(
            PreparationAuthorityService.Source.APPROVED_ANSWER, true));

        assertThat(service.assess(question)).satisfies(result -> {
            assertThat(result.readiness()).isEqualTo(EffectiveReadiness.READY);
            assertThat(result.authoritySource())
                .isEqualTo(PreparationAuthorityService.Source.APPROVED_ANSWER);
            assertThat(result.blocking()).isFalse();
        });
    }

    @Test void applicationApprovedAnswerAuthorityRemainsDistinct() {
        ApplicationQuestion question = question("application_specific", true);
        question.answer("User-approved application answer");
        question.approve();
        when(authority.applicationApproved("User-approved application answer"))
            .thenReturn(authority(
                PreparationAuthorityService.Source.APPLICATION_APPROVED_ANSWER, true));

        assertThat(service.assess(question)).satisfies(result -> {
            assertThat(result.readiness()).isEqualTo(EffectiveReadiness.READY);
            assertThat(result.authoritySource())
                .isEqualTo(PreparationAuthorityService.Source.APPLICATION_APPROVED_ANSWER);
        });
    }

    @Test void missingAuthorityAndContextualUnmappedQuestionsRemainUnresolved() {
        ApplicationQuestion mapped = question("email", true);
        when(authority.resolve("email","Sanitized question")).thenReturn(authority(
            PreparationAuthorityService.Source.NO_TRUSTED_ANSWER, false));
        assertThat(service.assess(mapped)).satisfies(result -> {
            assertThat(result.readiness()).isEqualTo(EffectiveReadiness.UNRESOLVED);
            assertThat(result.blocking()).isTrue();
        });

        ApplicationQuestion contextual = question(null, false);
        when(authority.resolve(null,"Sanitized question")).thenReturn(authority(
            PreparationAuthorityService.Source.NO_TRUSTED_ANSWER, false));
        assertThat(service.assess(contextual)).satisfies(result -> {
            assertThat(result.mappingState()).isEqualTo(MappingState.UNCONFIRMED);
            assertThat(result.readiness()).isEqualTo(EffectiveReadiness.UNRESOLVED);
            assertThat(result.blocking()).isFalse();
        });
    }

    private void assertReady(String key, PreparationAuthorityService.Source source) {
        ApplicationQuestion question = question(key, true);
        when(authority.resolve(key,"Sanitized question")).thenReturn(authority(source, true));

        assertThat(service.assess(question)).satisfies(result -> {
            assertThat(result.mappingState()).isEqualTo(MappingState.CONFIRMED);
            assertThat(result.authoritySource()).isEqualTo(source);
            assertThat(result.readiness()).isEqualTo(EffectiveReadiness.READY);
            assertThat(result.blocking()).isFalse();
        });
        assertThat(question.getStatus()).isEqualTo(QuestionEnums.Status.UNANSWERED);
        assertThat(question.getProposedAnswer()).isNull();
        assertThat(question.getApprovedAnswer()).isNull();
    }

    private ApplicationQuestion question(String key, boolean required) {
        JobOpportunity job = new JobOpportunity(null, "Sanitized Engineer", null, null,
            RemoteType.UNKNOWN, null, null, null, "USD", null, null, null,
            null, null, (short) 3, null, null, null);
        Application application = new Application(job, ApplicationStatus.SAVED, null, false,
            null, null, null, null, null, null, null, null, null, null, null, null,
            null, null, null);
        ReflectionTestUtils.setField(application, "id", 9L);
        ApplicationQuestion question = new ApplicationQuestion(application, null, key,
            "Sanitized question", AnswerType.TEXT, required,
            key == null ? Classification.CONTEXTUAL : Classification.VERIFIED_REUSABLE,
            Source.ATS);
        ReflectionTestUtils.setField(question, "externalQuestionKey", "ats-question");
        when(mappings.state(9L, "ats-question")).thenReturn(
            key == null ? MappingState.UNCONFIRMED : MappingState.CONFIRMED);
        return question;
    }

    private PreparationAuthorityService.Authority authority(
        PreparationAuthorityService.Source source, boolean available
    ) {
        return new PreparationAuthorityService.Authority(source, available,
            available ? "available" : null);
    }
}

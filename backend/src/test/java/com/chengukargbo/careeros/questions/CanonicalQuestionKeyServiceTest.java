package com.chengukargbo.careeros.questions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.chengukargbo.careeros.answers.ApprovedAnswerRepository;
import org.junit.jupiter.api.Test;

class CanonicalQuestionKeyServiceTest {
    @Test void profileCatalogIncludesFullNameButNoGenericAuthorizationOrSponsorshipKeys() {
        var service = new CanonicalQuestionKeyService(
            mock(QuestionTemplateRepository.class),
            mock(ApprovedAnswerRepository.class)
        );

        assertThat(service.all()).extracting(CanonicalQuestionKeyService.CanonicalKey::key)
            .contains("full_name", "email", "linkedin_url")
            .doesNotContain("work_authorization", "sponsorship_required");
    }
}

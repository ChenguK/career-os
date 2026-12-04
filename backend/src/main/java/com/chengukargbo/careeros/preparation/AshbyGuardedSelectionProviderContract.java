package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.questions.QuestionContext;

import org.springframework.stereotype.Component;

/** Rendered radio groups only. Other widgets fail the adapter's mandatory preflight. */
@Component
public final class AshbyGuardedSelectionProviderContract
        implements GuardedSelectionProviderContract {
    public boolean matches(QuestionContext c) {
        return c != null
                && "ASHBY".equals(c.provider())
                && c.classification() == QuestionContext.FormClassification.SURVEY
                && "VERIFIED".equals(c.confidence())
                && "ASHBY_FORM_CLASSIFICATION_V1".equals(c.observationVersion())
                && c.jobKey() != null
                && c.jobKey()
                        .matches(
                                "[A-Za-z0-9_-]+/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
                && c.sectionId() != null
                && c.sectionId().matches("section:[0-9]+")
                && java.util.Objects.equals(c.providerQuestionId(), c.fieldId());
    }

    public boolean liveVerified() {
        return true;
    }

    public String version() {
        return "ASHBY_RENDERED_RADIO_V2";
    }

    public boolean supports(String type) {
        return "SINGLE_SELECT".equals(type);
    }

    public boolean explicitOptionalSkipSupported() {
        return true;
    }
}

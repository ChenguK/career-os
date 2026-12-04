package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.questions.QuestionContext;

/** Provider opt-in requires verified selection AND complete submission participation contracts. */
public interface GuardedSelectionProviderContract {
    boolean matches(QuestionContext context);

    boolean liveVerified();

    String version();

    boolean supports(String type);

    boolean explicitOptionalSkipSupported();
}

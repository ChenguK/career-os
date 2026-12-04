package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.questions.QuestionContext;

/** Immutable, provider-neutral approved control/option scope. Not execution permission. */
public record SelectionExecutionBinding(
        String schemaVersion,
        String canonicalId,
        QuestionContext context,
        String questionFingerprint,
        String formFingerprint,
        String answerVersion,
        String contractVersion,
        String disposition,
        boolean required,
        String inputType,
        String optionSetHash,
        String selectedOptionId,
        String selectedValue,
        String availability,
        String conditionalState) {
    public SelectionExecutionBinding(
            String schemaVersion,
            String canonicalId,
            QuestionContext context,
            String questionFingerprint,
            String formFingerprint,
            String answerVersion,
            String contractVersion,
            String disposition,
            boolean required,
            String inputType,
            String optionSetHash,
            String selectedOptionId,
            String selectedValue) {
        this(
                schemaVersion,
                canonicalId,
                context,
                questionFingerprint,
                formFingerprint,
                answerVersion,
                contractVersion,
                disposition,
                required,
                inputType,
                optionSetHash,
                selectedOptionId,
                selectedValue,
                "AVAILABLE",
                "NONE");
    }

    public void validate() {
        if (!"AVAILABLE".equals(availability)
                || !"NONE".equals(conditionalState)
                || !"GUARDED_SELECTION_V1".equals(schemaVersion)
                || context == null
                || !"SINGLE_SELECT".equals(inputType)
                || !canonicalId.equals(context.canonicalIdentity())) {
            throw new IllegalArgumentException("Selection identity unsupported");
        }
        context.validate();
        for (String v :
                new String[] {questionFingerprint, formFingerprint, answerVersion, optionSetHash}) {
            if (v == null || !v.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("Selection version unavailable");
            }
        }
        if (contractVersion == null || contractVersion.isBlank()) {
            throw new IllegalArgumentException("Selection contract unavailable");
        }
        if ("SKIP".equals(disposition)) {
            if (required || selectedOptionId != null || selectedValue != null) {
                throw new IllegalArgumentException("Invalid approved skip");
            }
        } else if (!"ANSWER".equals(disposition)
                || selectedOptionId == null
                || selectedOptionId.isBlank()
                || selectedValue == null) {
            throw new IllegalArgumentException("Exact approved selection required");
        }
    }

    static String json(SelectionExecutionBinding binding) {
        try {
            return new tools.jackson.databind.ObjectMapper().writeValueAsString(binding);
        } catch (Exception e) {
            throw new IllegalArgumentException("Selection scope unavailable");
        }
    }

    static SelectionExecutionBinding read(String value) {
        try {
            var binding =
                    new tools.jackson.databind.ObjectMapper()
                            .readValue(value, SelectionExecutionBinding.class);
            binding.validate();
            return binding;
        } catch (Exception e) {
            throw new IllegalArgumentException("Selection scope unavailable");
        }
    }
}

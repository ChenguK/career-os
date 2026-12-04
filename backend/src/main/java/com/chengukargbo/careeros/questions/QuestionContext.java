package com.chengukargbo.careeros.questions;

/** Provider-neutral origin; null context means legacy, not inferred APPLICATION provenance. */
public record QuestionContext(
        FormClassification classification,
        String provider,
        String jobKey,
        String sourceFormId,
        String sectionId,
        String sectionLabel,
        String providerQuestionId,
        String fieldId,
        String observationVersion,
        String confidence) {
    public enum FormClassification {
        APPLICATION,
        SURVEY,
        UNKNOWN
    }

    public boolean survey() {
        return classification == FormClassification.SURVEY;
    }

    public String canonicalIdentity() {
        if (classification == FormClassification.APPLICATION) {
            return providerQuestionId;
        }
        try {
            return "survey:"
                    + java.util.HexFormat.of()
                            .formatHex(
                                    java.security.MessageDigest.getInstance("SHA-256")
                                            .digest(
                                                    new tools.jackson.databind.ObjectMapper()
                                                            .writeValueAsString(
                                                                    java.util.List.of(
                                                                            provider,
                                                                            jobKey,
                                                                            classification.name(),
                                                                            sourceFormId,
                                                                            sectionId,
                                                                            providerQuestionId))
                                                            .getBytes(
                                                                    java.nio.charset
                                                                            .StandardCharsets
                                                                            .UTF_8)));
        } catch (Exception e) {
            throw new IllegalArgumentException("Question identity could not be established");
        }
    }

    public void validate() {
        if (classification == null
                || classification == FormClassification.UNKNOWN
                || !"VERIFIED".equals(confidence)) {
            throw new IllegalArgumentException("Question classification is unsupported");
        }
        for (String value :
                new String[] {
                    provider,
                    jobKey,
                    sourceFormId,
                    sectionId,
                    providerQuestionId,
                    fieldId,
                    observationVersion
                }) {
            if (value == null || value.isBlank() || value.length() > 200) {
                throw new IllegalArgumentException("Question source identity is unavailable");
            }
        }
        if (sectionLabel != null && sectionLabel.length() > 1000) {
            throw new IllegalArgumentException("Question section label exceeds bound");
        }
    }
}

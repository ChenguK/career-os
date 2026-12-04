package com.chengukargbo.careeros.preparation;

/** Observed control metadata, never applicant values or permission to execute. */
public record ApplicantFieldEvidence(
        String accessibleLabel,
        String inputName,
        String inputId,
        String inputType,
        String autocomplete,
        String scopeLabel,
        String placeholder,
        String instructions,
        String interactionKind,
        String parentQuestionId,
        String conditionalControlId,
        Integer maxLength,
        Constraints constraints) {
    public record Constraints(
            boolean observed,
            String pattern,
            String min,
            String max,
            String inputMode,
            String validationMessage,
            boolean customError) {}

    public ApplicantFieldEvidence(
            String label,
            String name,
            String id,
            String type,
            String autocomplete,
            String scope,
            String placeholder,
            String instructions,
            String interaction,
            String parent,
            String conditional,
            Integer maxLength) {
        this(
                label,
                name,
                id,
                type,
                autocomplete,
                scope,
                placeholder,
                instructions,
                interaction,
                parent,
                conditional,
                maxLength,
                null);
    }

    public ApplicantFieldEvidence(
            String label,
            String name,
            String id,
            String type,
            String autocomplete,
            String scope,
            String placeholder,
            String instructions,
            String interaction,
            String parent,
            String conditional) {
        this(
                label,
                name,
                id,
                type,
                autocomplete,
                scope,
                placeholder,
                instructions,
                interaction,
                parent,
                conditional,
                null);
    }

    public ApplicantFieldEvidence(
            String label,
            String name,
            String id,
            String type,
            String autocomplete,
            String scope,
            String placeholder,
            String instructions,
            String interaction) {
        this(
                label,
                name,
                id,
                type,
                autocomplete,
                scope,
                placeholder,
                instructions,
                interaction,
                null,
                null);
    }

    public ApplicantFieldEvidence(
            String label, String name, String id, String type, String autocomplete, String scope) {
        this(label, name, id, type, autocomplete, scope, null, null, null);
    }

    public ApplicantFieldEvidence(
            String label, String name, String id, String type, String autocomplete) {
        this(label, name, id, type, autocomplete, null);
    }

    public ApplicantFieldEvidence {
        placeholder = clean(placeholder);
        instructions = clean(instructions);
        scopeLabel = scopeLabel == null ? null : scopeLabel.replaceAll("\\s+", " ").trim();
        accessibleLabel =
                accessibleLabel == null ? null : accessibleLabel.replaceAll("\\s+", " ").trim();
    }

    private static String clean(String value) {
        return value == null ? null : value.replaceAll("\\s+", " ").trim();
    }

    public boolean requiresStructuredSelection() {
        return "AUTOCOMPLETE".equals(interactionKind) || "CUSTOM_SELECTION".equals(interactionKind);
    }

    public void validate() {
        if ("ACCESSIBLE_COMBOBOX".equals(interactionKind)
                && (accessibleLabel == null
                        || accessibleLabel.isBlank()
                        || (inputId == null || inputId.isBlank())
                                && (inputName == null || inputName.isBlank())
                        || constraints == null
                        || !constraints.observed())) {
            throw new IllegalArgumentException("Accessible selection evidence is incomplete");
        }
        if (constraints != null) {
            for (String value :
                    new String[] {
                        constraints.pattern(),
                        constraints.min(),
                        constraints.max(),
                        constraints.inputMode(),
                        constraints.validationMessage()
                    }) {
                if (value != null
                        && (value.length() > 1000 || value.chars().anyMatch(c -> c < 32))) {
                    throw new IllegalArgumentException("Invalid observed control constraints");
                }
            }
        }
        if (maxLength != null && (maxLength < 0 || maxLength > 1000000)) {
            throw new IllegalArgumentException("Invalid employer answer length limit");
        }
        for (String value :
                new String[] {
                    accessibleLabel,
                    inputName,
                    inputId,
                    inputType,
                    autocomplete,
                    scopeLabel,
                    placeholder,
                    instructions,
                    interactionKind,
                    parentQuestionId,
                    conditionalControlId
                }) {
            if (value != null && (value.length() > 1000 || value.chars().anyMatch(c -> c < 32))) {
                throw new IllegalArgumentException("Invalid applicant field evidence");
            }
        }
    }
}

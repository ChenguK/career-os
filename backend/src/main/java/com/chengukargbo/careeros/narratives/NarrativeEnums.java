package com.chengukargbo.careeros.narratives;

public final class NarrativeEnums {
    private NarrativeEnums() {}

    public enum SemanticCategory {
        COVER_LETTER,
        ADDITIONAL_INFORMATION,
        WHY_THIS_COMPANY,
        WHY_THIS_ROLE,
        CUSTOM_APPLICATION_RESPONSE,
        OTHER_OPTIONAL_NARRATIVE
    }

    public enum ResponseStatus {
        DRAFT,
        APPROVED,
        REJECTED,
        REVISED,
        STALE
    }

    public enum GenerationBlocker {
        NONE,
        MISSING_AUTHORITATIVE_JOB_DESCRIPTION,
        MISSING_AUTHORITATIVE_RESUME_CONTENT,
        MISSING_COVER_LETTER_INSTRUCTIONS,
        MISSING_EMPLOYER_CONTEXT,
        WRITING_POLICY_UNKNOWN,
        USER_AUTHORSHIP_REQUIRED
    }
}

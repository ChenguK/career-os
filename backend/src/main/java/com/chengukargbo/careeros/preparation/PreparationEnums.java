package com.chengukargbo.careeros.preparation;

public final class PreparationEnums {
    private PreparationEnums() {}

    public enum PreparationCapability {
        NONE,
        SESSION_ONLY,
        INSPECTION,
        FIELD_PREPARATION,
        READY_FOR_REVIEW
    }

    public enum SessionState {
        INITIALIZED,
        OPENING,
        COLLECTING_QUESTIONS,
        WAITING_FOR_USER,
        PREPARING_FIELDS,
        READY_FOR_REVIEW,
        FAILED,
        CANCELLED,
        ABANDONED_UNCERTAIN;

        public boolean active() {
            return this != READY_FOR_REVIEW
                    && this != FAILED
                    && this != CANCELLED
                    && this != ABANDONED_UNCERTAIN;
        }
    }

    public enum IdentitySource {
        USER,
        ADAPTER
    }

    public enum MaterialType {
        RESUME,
        COVER_LETTER,
        OTHER
    }

    public enum ProviderFailureCode {
        ASHBY_FORM_ENTRY_NOT_FOUND,
        ASHBY_FORM_NOT_OPENED,
        ASHBY_APPLICATION_ROOT_NOT_FOUND,
        ASHBY_STABLE_FIELD_ID_MISSING,
        ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING,
        ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS,
        ASHBY_UNSUPPORTED_LAYOUT,
        ASHBY_OBSERVATION_PERSIST_FAILED,
        CUSTOM_VALIDATION_UNSUPPORTED,
        CUSTOM_REQUIREDNESS_UNRESOLVED,
        CUSTOM_FIELD_IDENTITY_MISSING,
        CUSTOM_FIELD_IDENTITY_AMBIGUOUS,
        CUSTOM_OPTION_IDENTITY_MISSING,
        CUSTOM_OPTION_IDENTITY_AMBIGUOUS,
        APPLICATION_FORM_NOT_FOUND,
        APPLICATION_FORM_AMBIGUOUS
    }

    public enum EventType {
        SESSION_INITIALIZED,
        SESSION_CANCELLED,
        SESSION_RETRY_INITIALIZED,
        FORM_OPENING,
        COLLECTING_QUESTIONS,
        OBSERVATION_CAPTURED,
        WAITING_FOR_USER,
        FIELD_PLAN_CREATED,
        FIELD_PREPARATION_COMPLETED,
        FIELD_PREPARATION_READY_FOR_REVIEW,
        FIELD_PREPARATION_FAILED,
        REVIEW_GENERATED,
        SESSION_PAUSED,
        SESSION_RESUMED,
        SESSION_FAILED,
        LEGACY_EXECUTION_ABANDONED_UNCERTAIN,
        TERMINAL_FIELD_ONLY_EXECUTION_ABANDONED_UNCERTAIN
    }
}

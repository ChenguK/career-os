package com.chengukargbo.careeros.preparation;

public final class QuestionMappingEnums {
    private QuestionMappingEnums() {}

    public enum MappingSource {
        EXACT_EXTERNAL_KEY,
        EXACT_TEXT,
        DETERMINISTIC_ALIAS,
        USER,
        ADAPTER
    }

    public enum MappingState {
        UNCONFIRMED,
        CONFIRMED,
        INTENTIONALLY_UNMAPPED,
        REVOKED
    }

    public enum MappingEventType {
        CONFIRMED,
        CHANGED,
        INTENTIONALLY_UNMAPPED,
        REVOKED
    }
}

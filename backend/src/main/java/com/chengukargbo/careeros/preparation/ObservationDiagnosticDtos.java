package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;

public final class ObservationDiagnosticDtos {
    private ObservationDiagnosticDtos() {}

    public enum Phase {
        FORM_DISCOVERY,
        SCHEMA_CAPTURE,
        CONTROL_COLLECTION,
        CONTROL_NORMALIZATION,
        CONTRACT_VALIDATION,
        SNAPSHOT_PERSISTENCE
    }

    public enum Provider {
        ASHBY,
        GREENHOUSE,
        GENERIC_HTML,
        CORPORATE_TOOLS,
        UNKNOWN
    }

    public enum Category {
        APPLICATION_DESTINATION_INVALID,
        APPLICATION_DESTINATION_MISMATCH,
        APPLICATION_VERIFICATION_UNCERTAIN,
        ASHBY_FORM_ENTRY_NOT_FOUND,
        ASHBY_FORM_NOT_OPENED,
        ASHBY_APPLICATION_ROOT_NOT_FOUND,
        ASHBY_STABLE_FIELD_ID_MISSING,
        ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING,
        ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS,
        ASHBY_UNSUPPORTED_LAYOUT,
        ASHBY_REQUIREDNESS_UNDETERMINED,
        ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED,
        ASHBY_SURVEY_IDENTITY_AMBIGUOUS,
        ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED,
        ASHBY_SURVEY_CONDITIONAL_UNSUPPORTED,
        ASHBY_SURVEY_EXTRACTION_INCOMPLETE,
        ASHBY_OBSERVATION_PERSIST_FAILED,
        CUSTOM_VALIDATION_UNSUPPORTED,
        CUSTOM_REQUIREDNESS_UNRESOLVED,
        CUSTOM_FIELD_IDENTITY_MISSING,
        CUSTOM_FIELD_IDENTITY_AMBIGUOUS,
        CUSTOM_OPTION_IDENTITY_MISSING,
        CUSTOM_OPTION_IDENTITY_AMBIGUOUS,
        APPLICATION_FORM_NOT_FOUND,
        APPLICATION_FORM_AMBIGUOUS,
        NAVIGATION_FAILED,
        NAVIGATION_TIMEOUT,
        BROWSER_DISCONNECTED,
        DESTINATION_RESTRICTED,
        APPLICATION_DESTINATION_IDENTITY_UNVERIFIED,
        APPLICATION_NAVIGATION_LIMIT,
        APPLICATION_LISTING_CLOSED,
        APPLICATION_APPLY_ACTION_UNVERIFIED,
        APPLICATION_SIGN_IN_REQUIRED,
        APPLICATION_SEARCH_RESULTS,
        APPLICATION_VERIFICATION_REQUIRED,
        OBSERVATION_INTERNAL_ERROR,
        OBSERVATION_PERSISTENCE_FAILED,
        WORKER_EXITED,
        WORKER_START_FAILED,
        FAILURE_REPORTING_FAILED
    }

    public enum BrowserCondition {
        AVAILABLE,
        VERIFICATION,
        POSSIBLE_VERIFICATION,
        AUTHENTICATION,
        INVALID_DESTINATION,
        IDENTITY_MISMATCH,
        CLOSED,
        NAVIGATION_FAILED,
        NAVIGATION_TIMEOUT,
        DISCONNECTED,
        RESTRICTED,
        UNRECOGNIZED,
        INSPECTION_FAILED
    }

    public enum BrowserSignal {
        VISIBLE_CHALLENGE_WIDGET,
        VISIBLE_VERIFICATION_INTERSTITIAL,
        AMBIGUOUS_VERIFICATION_HEADING,
        VISIBLE_AUTHENTICATION_FORM,
        VISIBLE_CLOSED_LISTING,
        VERIFIED_DESTINATION_MISMATCH,
        NAVIGATION_NOT_FOUND,
        HTTP_ERROR_WITHOUT_CHALLENGE_EVIDENCE,
        BROWSER_EVIDENCE_UNAVAILABLE
    }

    public record BrowserEvidence(
            @NotNull BrowserCondition condition,
            @NotNull @Size(max = 12) java.util.List<BrowserSignal> signals,
            @Min(0) @Max(2000) int visibleChallengeFrames) {}

    public enum InspectionStage {
        SHARED_CONTROLS,
        PROVIDER_AUGMENTATION
    }

    public enum IssueCause {
        MISSING_IDENTITY,
        DUPLICATE_IDENTITY,
        UPLOAD_IDENTITY,
        OPTIONS_UNAVAILABLE
    }

    public record ControlIssue(
            @NotNull IssueCause cause,
            @NotBlank @Size(max = 30) String tag,
            @NotBlank @Size(max = 30) String inputType,
            @Size(max = 120) String role,
            @Size(max = 300) String label,
            @Size(max = 120) String id,
            @Size(max = 120) String name,
            boolean required,
            boolean visible,
            boolean enabled,
            @Min(0) @Max(2000) int position,
            boolean upload,
            @NotNull @Size(max = 50) java.util.List<@Size(max = 300) String> options) {}

    public record PartialControl(
            @NotBlank @Size(max = 200) String externalId,
            @NotNull @Size(max = 300) String label,
            @NotBlank @Size(max = 30) String answerType,
            boolean required,
            @NotNull @Size(max = 50) java.util.List<@Size(max = 300) String> options) {}

    /** Stored only in the diagnostic journal; cannot become an executable form snapshot. */
    public record Inspection(
            @AssertFalse boolean complete,
            @NotNull InspectionStage stage,
            @NotNull @Size(min = 1, max = 200)
                    java.util.List<@jakarta.validation.Valid ControlIssue> issues,
            @NotNull @Size(max = 200)
                    java.util.List<@jakarta.validation.Valid PartialControl> controls) {}

    public enum ExceptionType {
        Error,
        TypeError,
        TimeoutError,
        Unknown
    }

    public enum Reason {
        DATABASE_DUPLICATE_ID,
        DATABASE_CHECK_REJECTED,
        DATABASE_MISSING_REQUIRED_COLUMN,
        DATABASE_VALUE_TOO_LONG,
        DATABASE_CONSTRAINT_REJECTED,
        DATABASE_UNAVAILABLE,
        BACKEND_VALIDATION_REJECTED,
        UNEXPECTED_BACKEND_ERROR
    }

    /** HTTP partial-knowledge contract. Core flags describe cumulative observed facts and are
     * required even before their event occurs. Failure metadata is absent on progress.
     * An absent reportingFailed means no reporting failure has been asserted, not that
     * a reporting attempt succeeded. Normalization is explicit, never a JSON primitive default. */
    public record Request(
            @NotNull Provider provider,
            @NotNull Phase phase,
            @NotNull Phase operation,
            @NotNull Boolean formDiscovered,
            @NotNull Boolean collectionBegan,
            @Min(0) @Max(2000) Integer controlCount,
            @NotNull Boolean normalizationBegan,
            @NotNull Boolean persistenceBegan,
            @NotNull Boolean persistenceCompleted,
            @NotNull Boolean providerMutated,
            @NotNull OffsetDateTime observedAt,
            Category category,
            ExceptionType exceptionType,
            @Min(100) @Max(599) Integer httpStatus,
            Boolean reportingFailed,
            Reason reason,
            @Min(100) @Max(599) Integer reportingHttpStatus,
            @jakarta.validation.Valid BrowserEvidence browserObservation,
            @jakarta.validation.Valid Inspection inspection) {
        public Request(
                Provider provider,
                Phase phase,
                Phase operation,
                Boolean formDiscovered,
                Boolean collectionBegan,
                Integer controlCount,
                Boolean normalizationBegan,
                Boolean persistenceBegan,
                Boolean persistenceCompleted,
                Boolean providerMutated,
                OffsetDateTime observedAt,
                Category category,
                ExceptionType exceptionType,
                Integer httpStatus,
                Boolean reportingFailed,
                Reason reason,
                Integer reportingHttpStatus,
                BrowserEvidence browserObservation) {
            this(
                    provider,
                    phase,
                    operation,
                    formDiscovered,
                    collectionBegan,
                    controlCount,
                    normalizationBegan,
                    persistenceBegan,
                    persistenceCompleted,
                    providerMutated,
                    observedAt,
                    category,
                    exceptionType,
                    httpStatus,
                    reportingFailed,
                    reason,
                    reportingHttpStatus,
                    browserObservation,
                    null);
        }

        public Request(
                Provider provider,
                Phase phase,
                Phase operation,
                Boolean formDiscovered,
                Boolean collectionBegan,
                Integer controlCount,
                Boolean normalizationBegan,
                Boolean persistenceBegan,
                Boolean persistenceCompleted,
                Boolean providerMutated,
                OffsetDateTime observedAt,
                Category category,
                ExceptionType exceptionType,
                Integer httpStatus,
                Boolean reportingFailed,
                Reason reason,
                Integer reportingHttpStatus) {
            this(
                    provider,
                    phase,
                    operation,
                    formDiscovered,
                    collectionBegan,
                    controlCount,
                    normalizationBegan,
                    persistenceBegan,
                    persistenceCompleted,
                    providerMutated,
                    observedAt,
                    category,
                    exceptionType,
                    httpStatus,
                    reportingFailed,
                    reason,
                    reportingHttpStatus,
                    null);
        }

        Evidence evidence() {
            return new Evidence(
                    provider,
                    phase,
                    operation,
                    formDiscovered,
                    collectionBegan,
                    controlCount,
                    normalizationBegan,
                    persistenceBegan,
                    persistenceCompleted,
                    providerMutated,
                    observedAt,
                    category,
                    exceptionType,
                    httpStatus,
                    Boolean.TRUE.equals(reportingFailed),
                    reason,
                    reportingHttpStatus,
                    browserObservation,
                    inspection);
        }
    }

    public record Evidence(
            @NotNull Provider provider,
            @NotNull Phase phase,
            @NotNull Phase operation,
            boolean formDiscovered,
            boolean collectionBegan,
            @Min(0) @Max(2000) Integer controlCount,
            boolean normalizationBegan,
            boolean persistenceBegan,
            boolean persistenceCompleted,
            boolean providerMutated,
            @NotNull OffsetDateTime observedAt,
            Category category,
            ExceptionType exceptionType,
            @Min(100) @Max(599) Integer httpStatus,
            boolean reportingFailed,
            Reason reason,
            @Min(100) @Max(599) Integer reportingHttpStatus,
            @jakarta.validation.Valid BrowserEvidence browserObservation,
            @jakarta.validation.Valid Inspection inspection) {
        public Evidence(
                Provider provider,
                Phase phase,
                Phase operation,
                boolean formDiscovered,
                boolean collectionBegan,
                Integer controlCount,
                boolean normalizationBegan,
                boolean persistenceBegan,
                boolean persistenceCompleted,
                boolean providerMutated,
                OffsetDateTime observedAt,
                Category category,
                ExceptionType exceptionType,
                Integer httpStatus,
                boolean reportingFailed,
                Reason reason,
                Integer reportingHttpStatus,
                BrowserEvidence browserObservation) {
            this(
                    provider,
                    phase,
                    operation,
                    formDiscovered,
                    collectionBegan,
                    controlCount,
                    normalizationBegan,
                    persistenceBegan,
                    persistenceCompleted,
                    providerMutated,
                    observedAt,
                    category,
                    exceptionType,
                    httpStatus,
                    reportingFailed,
                    reason,
                    reportingHttpStatus,
                    browserObservation,
                    null);
        }

        public Evidence(
                Provider provider,
                Phase phase,
                Phase operation,
                boolean formDiscovered,
                boolean collectionBegan,
                Integer controlCount,
                boolean normalizationBegan,
                boolean persistenceBegan,
                boolean persistenceCompleted,
                boolean providerMutated,
                OffsetDateTime observedAt,
                Category category,
                ExceptionType exceptionType,
                Integer httpStatus,
                boolean reportingFailed,
                Reason reason,
                Integer reportingHttpStatus) {
            this(
                    provider,
                    phase,
                    operation,
                    formDiscovered,
                    collectionBegan,
                    controlCount,
                    normalizationBegan,
                    persistenceBegan,
                    persistenceCompleted,
                    providerMutated,
                    observedAt,
                    category,
                    exceptionType,
                    httpStatus,
                    reportingFailed,
                    reason,
                    reportingHttpStatus,
                    null);
        }

        public Evidence(
                Provider provider,
                Phase phase,
                Phase operation,
                boolean formDiscovered,
                boolean collectionBegan,
                Integer controlCount,
                boolean normalizationBegan,
                boolean persistenceBegan,
                boolean persistenceCompleted,
                boolean providerMutated,
                OffsetDateTime observedAt,
                Category category,
                ExceptionType exceptionType,
                Integer httpStatus,
                boolean reportingFailed) {
            this(
                    provider,
                    phase,
                    operation,
                    formDiscovered,
                    collectionBegan,
                    controlCount,
                    normalizationBegan,
                    persistenceBegan,
                    persistenceCompleted,
                    providerMutated,
                    observedAt,
                    category,
                    exceptionType,
                    httpStatus,
                    reportingFailed,
                    null,
                    null);
        }
    }
}

package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;
import java.util.*;

public final class ProviderFormDtos {
    private ProviderFormDtos() {}

    public static final String INSPECTION_POLICY = "GUARDED_FORM_INSPECTION_V9";
    public static final String SAFETY_PROTOCOL = "NON_APPLICATION_CHANGING_OBSERVATION_V1";

    public enum Category {
        SURVEY_REVIEW_REQUIRED,
        REQUIRED_QUESTION_MISSING,
        QUESTION_IDENTITY_CHANGED,
        CONTROL_TYPE_CHANGED,
        QUESTION_MEANING_CHANGED,
        ANSWER_CHOICE_UNAVAILABLE,
        REQUIREDNESS_CHANGED,
        NEW_REQUIRED_QUESTION,
        REQUIRED_ATTESTATION_ADDED,
        OPTIONAL_QUESTION_MISSING,
        OPTIONAL_QUESTION_ADDED,
        DOCUMENT_CONTROL_MISSING,
        DOCUMENT_FORMAT_UNSUPPORTED,
        FORM_DESTINATION_CHANGED,
        PROVIDER_CHALLENGE_REQUIRED,
        SESSION_EXPIRED,
        PROVIDER_FORM_UNAVAILABLE,
        INSPECTION_TIMEOUT,
        SUBMISSION_CAPABILITY_UNAVAILABLE,
        UNKNOWN_FORM_INCOMPATIBILITY,
        REQUIREDNESS_UNDETERMINED,
        MISSING_APPROVED_REQUIRED_ANSWER,
        QUESTION_NOT_OBSERVABLE,
        INSPECTION_REQUEST_BLOCKED,
        INSPECTION_HYDRATION_INCOMPLETE,
        INSPECTION_PROVIDER_CHALLENGE,
        INSPECTION_EXTRACTION_FAILED,
        INSPECTION_NAVIGATION_BLOCKED,
        INSPECTION_UNKNOWN_FAILURE,
        INSPECTION_COMPLETED
    }

    public enum Stage {
        FORM_INSPECTION,
        COMPATIBILITY_VALIDATION,
        FINAL_FORM_VALIDATION
    }

    public enum Format {
        PDF,
        DOCX,
        ANY,
        OTHER
    }

    public enum ItemKind {
        QUESTION,
        DOCUMENT,
        FORM
    }

    public enum Control {
        TEXT,
        NUMBER,
        BOOLEAN,
        SINGLE_SELECT,
        MULTI_SELECT,
        FILE,
        NONE,
        UNKNOWN
    }

    public enum InspectionPhase {
        NAVIGATION,
        HYDRATION,
        EXTRACTION
    }

    public enum NavigationState {
        NOT_STARTED,
        LOADED,
        BLOCKED,
        FAILED
    }

    public enum ExtractionState {
        NOT_STARTED,
        COMPLETE,
        INCOMPLETE,
        FAILED
    }

    public enum RequestMethod {
        GET,
        HEAD,
        POST,
        PUT,
        PATCH,
        DELETE,
        OPTIONS,
        OTHER
    }

    public enum RequestOrigin {
        PROVIDER,
        ASSET,
        OTHER,
        UNEXPECTED
    }

    public enum RequestRoute {
        APPLICATION_VIEW,
        GRAPHQL,
        PUBLIC_ASSET,
        PROVIDER_DATA,
        APPLICATION_ACTION,
        BOOTSTRAP_MANIFEST,
        UNKNOWN
    }

    public enum RequestClass {
        PUBLIC_PAGE_READ,
        PUBLIC_RESOURCE_READ,
        PUBLIC_DATA_READ,
        VERIFIED_READ_ONLY_HYDRATION,
        GRAPHQL_QUERY_UNVERIFIED,
        APPLICATION_MUTATION,
        UNKNOWN_POST,
        BOOTSTRAP_MANIFEST,
        UNKNOWN_REQUEST
    }

    public enum Hydration {
        YES,
        NO,
        UNKNOWN
    }

    public enum ResourceType {
        DOCUMENT,
        SCRIPT,
        STYLESHEET,
        IMAGE,
        FONT,
        MEDIA,
        XHR,
        FETCH,
        EVENTSOURCE,
        WEBSOCKET,
        MANIFEST,
        OTHER
    }

    public enum DataOperationType {
        QUERY,
        MUTATION,
        SUBSCRIPTION,
        PERSISTED,
        BATCH,
        UNKNOWN
    }

    public enum VerificationCondition {
        REQUEST_LIMIT,
        VERIFIED_CONTRACT,
        RESPONSE_VALIDATED,
        METHOD_OR_RESOURCE,
        CONTENT_TYPE,
        ENDPOINT_PARAMETERS,
        VARIABLE_MISMATCH,
        HEADER_MISMATCH,
        RESPONSE_BOUND,
        RESPONSE_SCHEMA,
        RESPONSE_IDENTITY,
        GRAPHQL_ERROR,
        RESPONSE_REDIRECT,
        RESPONSE_STATUS,
        RESPONSE_CONTENT_TYPE,
        RESPONSE_UNAVAILABLE,
        UNVERIFIED_SEMANTICS,
        UNVERIFIED_DOCUMENT,
        BATCH_UNSUPPORTED,
        PERSISTED_QUERY_UNVERIFIED,
        MALFORMED_BODY,
        BODY_LIMIT,
        NON_QUERY,
        DESTINATION_MISMATCH
    }

    public enum DataEvidenceDecision {
        VERIFIED_INSPECTION_READ,
        INSUFFICIENT_EVIDENCE
    }

    public enum ResponseValidationStage {
        BODY,
        JSON_PARSE,
        ENVELOPE,
        SCHEMA,
        IDENTITY
    }

    public enum ResponseValidationRule {
        TYPE,
        ALLOWED_KEYS,
        BOUNDED_TEXT,
        ARRAY_BOUND,
        VARIANT,
        UNIQUE_ID,
        PRESENCE,
        EMPTY_INITIAL_VALUE,
        SIZE,
        JSON_PARSE,
        GRAPHQL_ERRORS,
        UUID,
        ROUTE_IDENTITY,
        VALIDATED
    }

    public enum ResponseExpectation {
        OBJECT,
        KNOWN_FIELDS,
        NONEMPTY_STRING,
        BOOLEAN,
        ARRAY,
        BOUNDED_ARRAY,
        KNOWN_VARIANT,
        UNIQUE_ID,
        PRESENT,
        EMPTY_VALUE,
        NONEMPTY_ARRAY,
        BOUNDED_BODY,
        VALID_JSON,
        ABSENT_OR_EMPTY_ARRAY,
        UUID,
        MATCHING_IDENTITY,
        VALID_RESPONSE
    }

    public enum ResponseObservedType {
        MISSING,
        NULL,
        ARRAY,
        OBJECT,
        STRING,
        BOOLEAN,
        NUMBER
    }

    public enum ResponseIdentity {
        NOT_CHECKED,
        MATCH,
        MISMATCH
    }

    public record ResponseContractEvidence(
            @NotNull @Pattern(regexp = "ASHBY_RESPONSE_DIAGNOSTICS_V1") String schemaVersion,
            @NotNull ResponseValidationStage stage,
            @NotNull
                    @Size(max = 256)
                    @Pattern(
                            regexp =
                                    "[$](?:[.](?:data|errors|jobPosting|organization|__typename|title|isListed|isConfidential|surveyForms|applicationForm|sections|fieldEntries|field|path|type|fieldValue|value|isRequired|isHidden|id|formControls|identifier|errorMessages|formErrors|sourceFormDefinitionId|organizationId|name|activeFeatureFlags|showCookieBanner|theme|hostedJobsPageSlug)(?:\\[\\])?)*")
                    String path,
            @NotNull ResponseValidationRule rule,
            @NotNull ResponseExpectation expected,
            @NotNull ResponseObservedType observed,
            @Min(0) @Max(2147483647) long responseBytes,
            @NotNull ResponseIdentity identity) {}

    public record ResponseMismatchCollection(
            @NotNull @Pattern(regexp = "ASHBY_RESPONSE_MISMATCHES_V1") String schemaVersion,
            @NotNull @Size(min = 1, max = 16) List<@Valid ResponseContractEvidence> items,
            @Min(1) @Max(4096) Integer totalMismatchCount,
            boolean truncated,
            @Min(0) @Max(4096) int workUnits) {}

    public record ProviderDataVerificationEvidence(
            @NotNull DataOperationType operationType,
            boolean knownDocument,
            boolean contractMatched,
            boolean responseReceived,
            @NotNull VerificationCondition condition,
            @Pattern(regexp = "ASHBY_PUBLIC_FORM_READ_V1") String contractVersion,
            DataEvidenceDecision decision,
            @Valid ResponseContractEvidence responseEvidence,
            @Valid ResponseMismatchCollection responseMismatches) {
        public ProviderDataVerificationEvidence(
                DataOperationType type,
                boolean known,
                boolean matched,
                boolean received,
                VerificationCondition condition,
                String version,
                DataEvidenceDecision decision,
                ResponseContractEvidence evidence) {
            this(type, known, matched, received, condition, version, decision, evidence, null);
        }

        public ProviderDataVerificationEvidence(
                DataOperationType type,
                boolean known,
                boolean matched,
                boolean received,
                VerificationCondition condition) {
            this(type, known, matched, received, condition, null, null, null, null);
        }

        public ProviderDataVerificationEvidence(
                DataOperationType type,
                boolean known,
                boolean matched,
                boolean received,
                VerificationCondition condition,
                String version,
                DataEvidenceDecision decision) {
            this(type, known, matched, received, condition, version, decision, null, null);
        }
    }

    public record RequestEvidence(
            @NotNull RequestMethod method,
            @NotNull RequestOrigin origin,
            @NotNull RequestRoute route,
            @NotNull RequestClass classification,
            boolean permitted,
            @NotNull Hydration hydration,
            @Pattern(regexp = "^[0-9a-f]{64}$") String operationHash,
            ResourceType resourceType,
            @Valid ProviderDataVerificationEvidence verification,
            @Valid InspectionAssessment assessment) {
        public RequestEvidence(
                RequestMethod method,
                RequestOrigin origin,
                RequestRoute route,
                RequestClass classification,
                boolean permitted,
                Hydration hydration,
                String hash,
                ResourceType resource,
                ProviderDataVerificationEvidence verification) {
            this(
                    method,
                    origin,
                    route,
                    classification,
                    permitted,
                    hydration,
                    hash,
                    resource,
                    verification,
                    null);
        }

        public RequestEvidence(
                RequestMethod method,
                RequestOrigin origin,
                RequestRoute route,
                RequestClass classification,
                boolean permitted,
                Hydration hydration,
                String hash,
                ResourceType resource) {
            this(
                    method,
                    origin,
                    route,
                    classification,
                    permitted,
                    hydration,
                    hash,
                    resource,
                    null,
                    null);
        }

        public RequestEvidence(
                RequestMethod method,
                RequestOrigin origin,
                RequestRoute route,
                RequestClass classification,
                boolean permitted,
                Hydration hydration,
                String hash) {
            this(
                    method,
                    origin,
                    route,
                    classification,
                    permitted,
                    hydration,
                    hash,
                    null,
                    null,
                    null);
        }
    }

    public enum ReadinessCondition {
        CONTAINER_MISSING,
        CONTAINER_AMBIGUOUS,
        CONTAINER_HIDDEN,
        PROVIDER_LOADING,
        CONTROLS_MISSING,
        EXPECTED_CONTROLS_MISSING,
        SUBMISSION_CONTROL_MISSING,
        STRUCTURE_UNSTABLE,
        READY
    }

    public enum DocumentState {
        LOADING,
        INTERACTIVE,
        COMPLETE
    }

    public enum ContainerKind {
        PROVIDER,
        NATIVE,
        NONE
    }

    public record ReadinessEvidence(
            @NotNull ReadinessCondition condition,
            @NotNull DocumentState documentState,
            @NotNull ContainerKind container,
            @Min(0) @Max(2000) int controlCount,
            @Min(0) @Max(32) int documentCount,
            @Min(0) @Max(2000) int submissionCount,
            @Min(0) @Max(2000) int childFrameCount,
            @Min(0) @Max(232) int missingExpectedCount,
            @NotNull @Size(max = 32)
                    List<@Pattern(regexp = "^[0-9a-f]{64}$") String> missingIdentityHashes,
            @Min(1) @Max(1000) int sampleCount,
            @Min(0) @Max(45000) int elapsedMs) {}

    public enum ApplicationNavigationState {
        UNKNOWN,
        OVERVIEW,
        ALREADY_SELECTED,
        FORM_RENDERED,
        SELECTED,
        UNAVAILABLE,
        AMBIGUOUS,
        UNEXPECTED_DESTINATION,
        UNSAFE_CONTROL,
        TIMEOUT,
        MUTATION_BLOCKED
    }

    public record ApplicationNavigationEvidence(
            @NotNull ApplicationNavigationState state, boolean needed, boolean attempted) {}

    public enum BootstrapState {
        NOT_DISCOVERED,
        NOT_REQUIRED,
        DECLARED,
        COMPLETE,
        BLOCKED,
        UNAVAILABLE,
        INVALID_RESPONSE
    }

    public enum BootstrapCondition {
        NONE,
        INVALID_DECLARATION,
        REQUEST_CONTRACT,
        REDIRECT,
        HTTP_STATUS,
        CONTENT_TYPE,
        RESPONSE_BOUND,
        MANIFEST_SCHEMA,
        TIMEOUT,
        FETCH_FAILED
    }

    public record BootstrapEvidence(
            @NotNull BootstrapState state,
            @NotNull BootstrapCondition condition,
            @Pattern(regexp = "^[0-9a-f]{64}$") String manifestIdentityHash) {}

    public enum DiscoveryStage {
        OBSERVING,
        CLASSIFYING,
        DISCOVERING,
        EVALUATING_ACTION,
        ACTING,
        VERIFYING,
        COMPLETE,
        NEEDS_HUMAN,
        BLOCKED,
        FAILED
    }

    public enum DiscoveryReason {
        FORM_VERIFIED,
        EXPLORING,
        NO_SAFE_ACTION,
        LOOP,
        LIMIT,
        DATA_REQUEST_BLOCKED,
        CHALLENGE,
        AUTHENTICATION,
        DESTINATION_CHANGED,
        FRAME_UNSUPPORTED,
        ACTION_FAILED
    }

    public enum InspectionActionCategory {
        OBSERVATION,
        VERIFIED_NAVIGATION,
        INSPECTION_DATA_REQUEST,
        APPLICATION_MUTATION,
        FINAL_SUBMISSION,
        UNKNOWN
    }

    public enum DiscoveryPageKind {
        JOB_OVERVIEW,
        APPLICATION_FORM,
        APPLICATION_LOADING,
        APPLICATION_UNAVAILABLE,
        AUTHENTICATION_REQUIRED,
        HUMAN_VERIFICATION_REQUIRED,
        UNEXPECTED_DESTINATION,
        UNKNOWN_PAGE
    }

    public enum EvidenceRequirement {
        AUTHORIZATION,
        TARGET,
        DESTINATION,
        SEMANTICS,
        PAYLOAD,
        RESPONSE,
        APPLICANT_TRANSMISSION,
        PERSISTENCE,
        HISTORICAL_RECOVERY
    }

    public enum DiscoverySource {
        DOM,
        NATIVE_SEMANTICS,
        PROVIDER_CONTRACT,
        MODEL_SUGGESTION
    }

    public enum DiscoveryPurpose {
        OBSERVE_STRUCTURE,
        REVEAL_APPLICATION,
        RETRIEVE_FORM_DATA,
        CHANGE_APPLICATION,
        SUBMIT_APPLICATION,
        UNKNOWN
    }

    public enum DiscoveryDecision {
        AUTHORIZED_INSPECTION,
        NO_INSPECTION_AUTHORITY,
        CONSEQUENTIAL_ACTION,
        UNKNOWN_EFFECTS,
        EVIDENCE_INCOMPLETE,
        UNTRUSTED_PROPOSAL
    }

    public enum DiscoveryConfidence {
        ESTABLISHED,
        UNCERTAIN
    }

    public enum DiscoveryConsequences {
        INCIDENTAL_VIEW_EFFECTS,
        APPLICATION_CHANGE,
        UNKNOWN
    }

    public enum HistoricalOutcome {
        RESOLVED,
        INDETERMINATE,
        UNKNOWN
    }

    public record InspectionAssessment(
            @NotNull InspectionActionCategory category,
            @Pattern(regexp = "^[0-9a-f]{64}$") String identityHash,
            @NotNull DiscoverySource source,
            @NotNull DiscoveryPurpose purpose,
            @NotNull DiscoveryConfidence confidence,
            boolean permitted,
            @NotNull DiscoveryDecision reason,
            @NotNull @Size(max = 9) List<EvidenceRequirement> needed,
            @NotNull @Size(max = 9) List<EvidenceRequirement> assumptions,
            @NotNull DiscoveryConsequences potentialConsequences,
            @NotNull HistoricalOutcome historicalOutcome) {}

    public record DiscoveryObservation(
            @Pattern(regexp = "^[0-9a-f]{64}$") String stateHash,
            @Pattern(regexp = "^[0-9a-f]{64}$") String originHash,
            @Pattern(regexp = "^[0-9a-f]{64}$") String routeHash,
            @Pattern(regexp = "^[0-9a-f]{64}$") String titleHash,
            @NotNull @Size(max = 8) List<@Pattern(regexp = "^[0-9a-f]{64}$") String> headingHashes,
            @NotNull DiscoveryPageKind pageKind,
            @Min(0) @Max(200) int formCount,
            @Min(0) @Max(2000) int controlCount,
            @Min(0) @Max(2000) int questionGroupCount,
            @Min(0) @Max(2000) int documentCount,
            @Min(0) @Max(24) int tabCount,
            @Min(0) @Max(24) int selectedTabCount,
            @Min(0) @Max(2000) int linkCount,
            @Min(0) @Max(2000) int buttonCount,
            @Min(0) @Max(2000) int expandableCount,
            @Min(0) @Max(2000) int loadingCount,
            @Min(0) @Max(2000) int frameCount,
            @Min(0) @Max(200) int frameFormCount,
            boolean belowFold,
            boolean challenge,
            boolean authentication,
            @NotNull @Size(max = 24)
                    List<@Pattern(regexp = "^[0-9a-f]{64}$") String> targetHashes) {}

    public enum DiscoveryCandidateKind {
        PROVIDER_NAVIGATION,
        APPLICATION_LINK,
        EXPAND_SECTION,
        WAIT_STRUCTURE,
        INSPECT_FRAME
    }

    public enum DiscoveryGoal {
        REVEAL_APPLICATION
    }

    public enum DiscoveryExpectedChange {
        FORM_VISIBLE,
        STRUCTURE_CHANGED,
        FRAME_CLASSIFIED
    }

    public enum DiscoveryVerification {
        SEMANTIC_READINESS,
        STRUCTURAL_OBSERVATION
    }

    public enum DiscoveryStop {
        DESTINATION_CHANGED_OR_REQUEST_BLOCKED
    }

    public record DiscoveryCandidate(
            @NotNull DiscoveryCandidateKind kind,
            @Pattern(regexp = "^[0-9a-f]{64}$") String identityHash,
            @NotNull DiscoveryGoal goal,
            @NotNull DiscoveryExpectedChange expectedChange,
            @NotNull DiscoveryVerification verification,
            @NotNull DiscoveryStop stop,
            @NotNull @Valid InspectionAssessment assessment) {}

    public record DiscoveryEvidence(
            @Pattern(regexp = "ADAPTIVE_PAGE_DISCOVERY_V1") String version,
            @NotNull DiscoveryStage stage,
            @NotNull DiscoveryReason reason,
            @NotNull @Size(max = 48) List<DiscoveryStage> transitions,
            @NotNull @Size(max = 16) List<@Valid DiscoveryObservation> observations,
            @NotNull @Size(max = 12) List<@Valid DiscoveryCandidate> candidates,
            @Min(0) @Max(6) int actions,
            @Min(0) @Max(2) int navigationAttempts) {}

    public record InspectionEvidence(
            @Pattern(regexp = "GUARDED_FORM_INSPECTION_V[23456789]") String policyVersion,
            @NotNull InspectionPhase phase,
            @NotNull NavigationState navigationState,
            @NotNull ExtractionState extractionState,
            @Min(100) @Max(599) Integer responseStatus,
            @NotNull @Size(max = 24) List<@Valid RequestEvidence> requests,
            @Valid ReadinessEvidence readiness,
            @Valid ApplicationNavigationEvidence applicationNavigation,
            @Valid BootstrapEvidence bootstrap,
            @Valid DiscoveryEvidence discovery) {
        public InspectionEvidence(
                String version,
                InspectionPhase phase,
                NavigationState navigation,
                ExtractionState extraction,
                Integer response,
                List<RequestEvidence> requests,
                ReadinessEvidence readiness,
                ApplicationNavigationEvidence applicationNavigation,
                BootstrapEvidence bootstrap) {
            this(
                    version,
                    phase,
                    navigation,
                    extraction,
                    response,
                    requests,
                    readiness,
                    applicationNavigation,
                    bootstrap,
                    null);
        }

        public InspectionEvidence(
                String version,
                InspectionPhase phase,
                NavigationState navigation,
                ExtractionState extraction,
                Integer response,
                List<RequestEvidence> requests,
                ReadinessEvidence readiness) {
            this(
                    version,
                    phase,
                    navigation,
                    extraction,
                    response,
                    requests,
                    readiness,
                    null,
                    null,
                    null);
        }

        public InspectionEvidence(
                String version,
                InspectionPhase phase,
                NavigationState navigation,
                ExtractionState extraction,
                Integer response,
                List<RequestEvidence> requests) {
            this(
                    version,
                    phase,
                    navigation,
                    extraction,
                    response,
                    requests,
                    null,
                    null,
                    null,
                    null);
        }
    }

    public record Diagnostic(
            @Min(1) @Max(2) int schemaVersion,
            @NotNull Stage stage,
            @NotNull Category category,
            ObservationDiagnosticDtos.Category providerObservationCode,
            @NotNull ItemKind itemKind,
            @Pattern(regexp = "^[0-9a-f]{64}$") String requirementIdentityHash,
            @NotNull Control expectedControlType,
            @NotNull Control observedControlType,
            Boolean expectedRequired,
            Boolean observedRequired,
            @Min(0) @Max(2000) Integer expectedOptionCount,
            @Min(0) @Max(2000) Integer observedOptionCount,
            @Pattern(regexp = "^[0-9a-f]{64}$") String expectedSemanticHash,
            @Pattern(regexp = "^[0-9a-f]{64}$") String observedSemanticHash,
            boolean material,
            boolean applicantInputRequired,
            boolean readOnlyReinspectionSupported,
            Format expectedFormat,
            @NotNull @Size(max = 4) List<@NotNull Format> observedFormats,
            @Valid InspectionEvidence inspectionEvidence) {
        public Diagnostic(
                int version,
                Stage stage,
                Category category,
                ObservationDiagnosticDtos.Category code,
                ItemKind kind,
                String identity,
                Control expected,
                Control observed,
                Boolean expectedRequired,
                Boolean observedRequired,
                Integer expectedOptions,
                Integer observedOptions,
                String expectedHash,
                String observedHash,
                boolean material,
                boolean input,
                boolean reinspection,
                Format format,
                List<Format> formats) {
            this(
                    version,
                    stage,
                    category,
                    code,
                    kind,
                    identity,
                    expected,
                    observed,
                    expectedRequired,
                    observedRequired,
                    expectedOptions,
                    observedOptions,
                    expectedHash,
                    observedHash,
                    material,
                    input,
                    reinspection,
                    format,
                    formats,
                    null);
        }
    }

    public record ExecutionDiagnostic(
            @NotNull Long attemptId,
            @NotEmpty @Size(max = 64) List<@Valid Diagnostic> diagnostics) {}

    public record SafetyDeclaration(@NotNull Long attemptId, @NotBlank String protocolVersion) {}

    public record Consent(
            @NotNull UUID requestKey,
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String expectedScopeHash,
            @AssertTrue boolean acknowledged) {}

    public record Acknowledge(
            UUID inspectionId,
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String expectedScopeHash,
            @AssertTrue boolean acknowledged) {}

    public record Claim(@NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String claimToken) {}

    public record ExpectedDocument(
            String externalId,
            String materialType,
            String mime,
            String extension,
            boolean required) {}

    public record Contract(
            UUID inspectionId,
            Long applicationId,
            UUID providerUploadOperationId,
            Long preparationApprovalId,
            Long preparationSessionId,
            Long snapshotId,
            String scopeHash,
            String provider,
            ObservationDtos.FormIdentityInput identity,
            List<ObservationDtos.QuestionResponse> questions,
            List<ExpectedDocument> documents,
            List<String> restoredExternalIds,
            String inspectionPolicyVersion,
            String safetyContractVersion,
            int maximumDurationMs,
            boolean readOnly,
            boolean restoreAuthorized,
            boolean uploadAuthorized,
            boolean draftPersistenceAuthorized,
            boolean submissionAuthorized) {}

    public record Result(
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String claimToken,
            ObservationDtos.SnapshotInput observation,
            @NotNull @Size(max = 64) List<@Valid Diagnostic> diagnostics,
            boolean submissionCapabilitySupported,
            boolean applicationChangingActionAttempted) {}

    public enum Action {
        INSPECT_EMPLOYER_FORM,
        INSPECTING,
        REVIEW_RECOVERY,
        REVIEW_CHANGES,
        BLOCKED,
        PREPARATION_REVIEW
    }

    public record View(
            UUID operationId,
            String scopeHash,
            UUID inspectionId,
            String inspectionState,
            Action action,
            String title,
            String message,
            boolean canInspect,
            boolean canAcknowledgeRecovery,
            boolean canReviewChanges,
            boolean historicalOutcomeResolved,
            OffsetDateTime inspectedAt) {}

    static String applicantMessage(Diagnostic diagnostic) {
        if (diagnostic.providerObservationCode() != null
                && diagnostic.providerObservationCode().name().startsWith("ASHBY_SURVEY_")) {
            return "The employer has survey questions CareerOS cannot yet reliably classify. Your application and approved work are saved.";
        }
        if (diagnostic.category() == Category.SURVEY_REVIEW_REQUIRED) {
            return "Employer survey questions are available for review. Optional questions may be left unanswered. Your saved answers and documents are preserved.";
        }
        var evidence = diagnostic.inspectionEvidence();
        if (evidence != null
                && evidence.bootstrap() != null
                && Set.of(
                                BootstrapState.BLOCKED,
                                BootstrapState.UNAVAILABLE,
                                BootstrapState.INVALID_RESPONSE)
                        .contains(evidence.bootstrap().state())) {
            return "CareerOS couldn't load a required employer application resource. Your saved application is unchanged.";
        }
        if (evidence != null
                && evidence.requests().stream()
                        .anyMatch(
                                request ->
                                        request.verification() != null
                                                && request.verification().contractVersion() != null
                                                && Set.of(
                                                                VerificationCondition
                                                                        .VARIABLE_MISMATCH,
                                                                VerificationCondition
                                                                        .HEADER_MISMATCH,
                                                                VerificationCondition
                                                                        .ENDPOINT_PARAMETERS,
                                                                VerificationCondition
                                                                        .METHOD_OR_RESOURCE,
                                                                VerificationCondition.CONTENT_TYPE,
                                                                VerificationCondition.REQUEST_LIMIT)
                                                        .contains(
                                                                request.verification()
                                                                        .condition()))) {
            return "CareerOS blocked employer form data because the request did not match this job's verified inspection contract. Your application remains unchanged.";
        }
        if (evidence != null
                && evidence.requests().stream()
                        .anyMatch(
                                request ->
                                        request.verification() != null
                                                && request.verification().condition()
                                                        == VerificationCondition
                                                                .RESPONSE_IDENTITY)) {
            return "CareerOS could not verify that the employer data belongs to this employer and job. Your application remains unchanged.";
        }
        if (evidence != null
                && evidence.requests().stream()
                        .anyMatch(
                                request ->
                                        request.verification() != null
                                                && Set.of(
                                                                VerificationCondition
                                                                        .RESPONSE_SCHEMA,
                                                                VerificationCondition
                                                                        .RESPONSE_IDENTITY,
                                                                VerificationCondition.GRAPHQL_ERROR,
                                                                VerificationCondition
                                                                        .RESPONSE_REDIRECT,
                                                                VerificationCondition
                                                                        .RESPONSE_STATUS,
                                                                VerificationCondition
                                                                        .RESPONSE_CONTENT_TYPE,
                                                                VerificationCondition
                                                                        .RESPONSE_BOUND,
                                                                VerificationCondition
                                                                        .RESPONSE_UNAVAILABLE)
                                                        .contains(
                                                                request.verification()
                                                                        .condition()))) {
            return "CareerOS received employer form data that did not match the verified inspection contract. Your application remains unchanged.";
        }
        if (diagnostic.category() == Category.INSPECTION_NAVIGATION_BLOCKED
                && evidence != null
                && evidence.discovery() != null
                && Set.of(DiscoveryStage.NEEDS_HUMAN, DiscoveryStage.FAILED)
                        .contains(evidence.discovery().stage())) {
            return "CareerOS could not safely locate the employer application. Your approved work is saved.";
        }
        if (diagnostic.category() == Category.INSPECTION_NAVIGATION_BLOCKED) {
            return "CareerOS reached the employer page but could not safely open the application section. Your application is saved.";
        }
        if (diagnostic.category() == Category.INSPECTION_REQUEST_BLOCKED
                && evidence != null
                && evidence.requests().stream()
                        .anyMatch(
                                request ->
                                        !request.permitted()
                                                && request.classification()
                                                        == RequestClass.GRAPHQL_QUERY_UNVERIFIED)) {
            return "CareerOS could not verify that a required employer data request was safe to perform. Your application remains unchanged.";
        }
        if (diagnostic.category() == Category.INSPECTION_REQUEST_BLOCKED
                && evidence != null
                && evidence.requests().stream()
                        .noneMatch(
                                request ->
                                        !request.permitted()
                                                && request.hydration() == Hydration.YES)) {
            return "CareerOS blocked an unverified browser request and could not verify the complete form. Your application is saved.";
        }
        if (diagnostic.category() == Category.INSPECTION_HYDRATION_INCOMPLETE
                && evidence != null
                && evidence.readiness() != null) {
            return switch (evidence.readiness().condition()) {
                case CONTAINER_MISSING ->
                        "CareerOS reached the employer page, but the application form did not appear. Your application is saved.";
                case CONTAINER_AMBIGUOUS ->
                        "CareerOS could not identify a unique application form on the employer page. Your application is saved.";
                case CONTAINER_HIDDEN ->
                        "The employer application form is not currently visible. Your application is saved.";
                case PROVIDER_LOADING, CONTROLS_MISSING ->
                        "The employer application form has not finished rendering its controls. Your application is saved.";
                case STRUCTURE_UNSTABLE ->
                        "The employer form kept changing while CareerOS inspected it. Your application is saved.";
                default -> applicantMessage(diagnostic.category());
            };
        }
        return applicantMessage(diagnostic.category());
    }

    static String applicantMessage(Category category) {
        return switch (category) {
            case DOCUMENT_CONTROL_MISSING, DOCUMENT_FORMAT_UNSUPPORTED ->
                    "The employer's document requirement changed. Review your selected documents before continuing.";
            case REQUIREDNESS_CHANGED, MISSING_APPROVED_REQUIRED_ANSWER ->
                    "Required employer questions need review. Your existing answers and documents are saved.";
            case REQUIRED_QUESTION_MISSING,
                            QUESTION_IDENTITY_CHANGED,
                            CONTROL_TYPE_CHANGED,
                            QUESTION_MEANING_CHANGED,
                            ANSWER_CHOICE_UNAVAILABLE,
                            NEW_REQUIRED_QUESTION,
                            REQUIRED_ATTESTATION_ADDED,
                            OPTIONAL_QUESTION_MISSING ->
                    "The employer changed an application question. Review the updated question before continuing.";
            case INSPECTION_PROVIDER_CHALLENGE, PROVIDER_CHALLENGE_REQUIRED ->
                    "The employer requires human verification. Your application is saved.";
            case INSPECTION_REQUEST_BLOCKED ->
                    "CareerOS could not finish inspecting the form because a required browser request was blocked. Your application is saved.";
            case INSPECTION_EXTRACTION_FAILED, REQUIREDNESS_UNDETERMINED ->
                    "The employer's form loaded, but CareerOS could not reliably identify all its questions or controls. Your application is saved.";
            case INSPECTION_HYDRATION_INCOMPLETE ->
                    "CareerOS could see part of the application form but could not verify all required controls. Your application is saved.";
            case QUESTION_NOT_OBSERVABLE ->
                    "CareerOS could not verify all employer requirements. Your application is saved.";
            case FORM_DESTINATION_CHANGED ->
                    "The employer application destination changed. Review the application before continuing.";
            default -> "CareerOS couldn't verify the employer's form. Your application is saved.";
        };
    }
}

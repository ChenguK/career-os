package com.chengukargbo.careeros.preparation;

import java.time.OffsetDateTime;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public final class ProviderFormDtos {
 private ProviderFormDtos() {}
 public static final String INSPECTION_POLICY="GUARDED_FORM_INSPECTION_V2";
 public static final String SAFETY_PROTOCOL="NON_APPLICATION_CHANGING_OBSERVATION_V1";
 public enum Category {
  REQUIRED_QUESTION_MISSING,QUESTION_IDENTITY_CHANGED,CONTROL_TYPE_CHANGED,QUESTION_MEANING_CHANGED,
  ANSWER_CHOICE_UNAVAILABLE,REQUIREDNESS_CHANGED,NEW_REQUIRED_QUESTION,REQUIRED_ATTESTATION_ADDED,
  OPTIONAL_QUESTION_MISSING,OPTIONAL_QUESTION_ADDED,DOCUMENT_CONTROL_MISSING,DOCUMENT_FORMAT_UNSUPPORTED,
  FORM_DESTINATION_CHANGED,PROVIDER_CHALLENGE_REQUIRED,SESSION_EXPIRED,PROVIDER_FORM_UNAVAILABLE,
  INSPECTION_TIMEOUT,SUBMISSION_CAPABILITY_UNAVAILABLE,UNKNOWN_FORM_INCOMPATIBILITY,
  REQUIREDNESS_UNDETERMINED,MISSING_APPROVED_REQUIRED_ANSWER,QUESTION_NOT_OBSERVABLE,INSPECTION_REQUEST_BLOCKED,
  INSPECTION_HYDRATION_INCOMPLETE,INSPECTION_PROVIDER_CHALLENGE,INSPECTION_EXTRACTION_FAILED,INSPECTION_NAVIGATION_BLOCKED,INSPECTION_UNKNOWN_FAILURE,INSPECTION_COMPLETED
 }
 public enum Stage {FORM_INSPECTION,COMPATIBILITY_VALIDATION,FINAL_FORM_VALIDATION}
 public enum Format {PDF,DOCX,ANY,OTHER}
 public enum ItemKind {QUESTION,DOCUMENT,FORM}
 public enum Control {TEXT,NUMBER,BOOLEAN,SINGLE_SELECT,MULTI_SELECT,FILE,NONE,UNKNOWN}
 public enum InspectionPhase { NAVIGATION,HYDRATION,EXTRACTION }
 public enum NavigationState { NOT_STARTED,LOADED,BLOCKED,FAILED }
 public enum ExtractionState { NOT_STARTED,COMPLETE,INCOMPLETE,FAILED }
 public enum RequestMethod { GET,HEAD,POST,PUT,PATCH,DELETE,OPTIONS,OTHER }
 public enum RequestOrigin { PROVIDER,ASSET,OTHER,UNEXPECTED }
 public enum RequestRoute { APPLICATION_VIEW,GRAPHQL,PUBLIC_ASSET,PROVIDER_DATA,APPLICATION_ACTION,UNKNOWN }
 public enum RequestClass { PUBLIC_PAGE_READ,PUBLIC_RESOURCE_READ,PUBLIC_DATA_READ,VERIFIED_READ_ONLY_HYDRATION,GRAPHQL_QUERY_UNVERIFIED,APPLICATION_MUTATION,UNKNOWN_POST,UNKNOWN_REQUEST }
 public enum Hydration { YES,NO,UNKNOWN }
 public record RequestEvidence(@NotNull RequestMethod method,@NotNull RequestOrigin origin,@NotNull RequestRoute route,@NotNull RequestClass classification,boolean permitted,@NotNull Hydration hydration,@Pattern(regexp="^[0-9a-f]{64}$") String operationHash) {}
 public record InspectionEvidence(@Pattern(regexp="GUARDED_FORM_INSPECTION_V2") String policyVersion,@NotNull InspectionPhase phase,@NotNull NavigationState navigationState,@NotNull ExtractionState extractionState,@Min(100) @Max(599) Integer responseStatus,@NotNull @Size(max=24) List<@Valid RequestEvidence> requests) {}
 public record Diagnostic(@Min(1) @Max(2) int schemaVersion,@NotNull Stage stage,@NotNull Category category,
  ObservationDiagnosticDtos.Category providerObservationCode,@NotNull ItemKind itemKind,@Pattern(regexp="^[0-9a-f]{64}$") String requirementIdentityHash,
  @NotNull Control expectedControlType,@NotNull Control observedControlType,
  Boolean expectedRequired,Boolean observedRequired,@Min(0) @Max(2000) Integer expectedOptionCount,
  @Min(0) @Max(2000) Integer observedOptionCount,@Pattern(regexp="^[0-9a-f]{64}$") String expectedSemanticHash,
  @Pattern(regexp="^[0-9a-f]{64}$") String observedSemanticHash,boolean material,
  boolean applicantInputRequired,boolean readOnlyReinspectionSupported,Format expectedFormat,@NotNull @Size(max=4) List<@NotNull Format> observedFormats,@Valid InspectionEvidence inspectionEvidence) {
  public Diagnostic(int version,Stage stage,Category category,ObservationDiagnosticDtos.Category code,ItemKind kind,String identity,Control expected,Control observed,Boolean expectedRequired,Boolean observedRequired,Integer expectedOptions,Integer observedOptions,String expectedHash,String observedHash,boolean material,boolean input,boolean reinspection,Format format,List<Format> formats){this(version,stage,category,code,kind,identity,expected,observed,expectedRequired,observedRequired,expectedOptions,observedOptions,expectedHash,observedHash,material,input,reinspection,format,formats,null);}
 }
 public record ExecutionDiagnostic(@NotNull Long attemptId,@NotEmpty @Size(max=64) List<@Valid Diagnostic> diagnostics) {}
 public record SafetyDeclaration(@NotNull Long attemptId,@NotBlank String protocolVersion) {}
 public record Consent(@NotNull UUID requestKey,@NotBlank @Pattern(regexp="^[0-9a-f]{64}$") String expectedScopeHash,@AssertTrue boolean acknowledged) {}
 public record Acknowledge(UUID inspectionId,@NotBlank @Pattern(regexp="^[0-9a-f]{64}$") String expectedScopeHash,@AssertTrue boolean acknowledged) {}
 public record Claim(@NotBlank @Pattern(regexp="^[0-9a-f]{64}$") String claimToken) {}
 public record ExpectedDocument(String externalId,String materialType,String mime,String extension,boolean required) {}
 public record Contract(UUID inspectionId,Long applicationId,UUID providerUploadOperationId,
  Long preparationApprovalId,Long preparationSessionId,Long snapshotId,String scopeHash,String provider,
  ObservationDtos.FormIdentityInput identity,List<ObservationDtos.QuestionResponse> questions,
  List<ExpectedDocument> documents,List<String> restoredExternalIds,
  String inspectionPolicyVersion,String safetyContractVersion,int maximumDurationMs,boolean readOnly,boolean restoreAuthorized,
  boolean uploadAuthorized,boolean draftPersistenceAuthorized,boolean submissionAuthorized) {}
 public record Result(@NotBlank @Pattern(regexp="^[0-9a-f]{64}$") String claimToken,
  ObservationDtos.SnapshotInput observation,@NotNull @Size(max=64) List<@Valid Diagnostic> diagnostics,
  boolean submissionCapabilitySupported,boolean applicationChangingActionAttempted) {}
 public enum Action {INSPECT_EMPLOYER_FORM,INSPECTING,REVIEW_RECOVERY,REVIEW_CHANGES,BLOCKED,PREPARATION_REVIEW}
 public record View(UUID operationId,String scopeHash,UUID inspectionId,String inspectionState,Action action,
  String title,String message,boolean canInspect,boolean canAcknowledgeRecovery,boolean canReviewChanges,
  boolean historicalOutcomeResolved,OffsetDateTime inspectedAt) {}
 static String applicantMessage(Category category) {
  return switch(category) {
   case DOCUMENT_CONTROL_MISSING,DOCUMENT_FORMAT_UNSUPPORTED->"The employer's document requirement changed. Review your selected documents before continuing.";
   case REQUIREDNESS_CHANGED,MISSING_APPROVED_REQUIRED_ANSWER->"Required employer questions need review. Your existing answers and documents are saved.";
   case REQUIRED_QUESTION_MISSING,QUESTION_IDENTITY_CHANGED,CONTROL_TYPE_CHANGED,QUESTION_MEANING_CHANGED,
    ANSWER_CHOICE_UNAVAILABLE,NEW_REQUIRED_QUESTION,REQUIRED_ATTESTATION_ADDED,OPTIONAL_QUESTION_MISSING->"The employer changed an application question. Review the updated question before continuing.";
   case INSPECTION_PROVIDER_CHALLENGE,PROVIDER_CHALLENGE_REQUIRED->"The employer requires human verification. Your application is saved.";
   case INSPECTION_REQUEST_BLOCKED->"CareerOS blocked an unverified employer request while inspecting the form. Your application is saved; further investigation is needed.";
   case INSPECTION_HYDRATION_INCOMPLETE,QUESTION_NOT_OBSERVABLE,REQUIREDNESS_UNDETERMINED->"CareerOS could not verify all employer requirements. Your application is saved.";
   case FORM_DESTINATION_CHANGED->"The employer application destination changed. Review the application before continuing.";
   default->"CareerOS couldn't verify the employer's form. Your application is saved.";
  };
 }
}

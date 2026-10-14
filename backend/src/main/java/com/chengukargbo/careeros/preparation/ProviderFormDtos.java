package com.chengukargbo.careeros.preparation;

import java.time.OffsetDateTime;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public final class ProviderFormDtos {
 private ProviderFormDtos() {}
 public static final String SAFETY_PROTOCOL="NON_APPLICATION_CHANGING_OBSERVATION_V1";
 public enum Category {
  REQUIRED_QUESTION_MISSING,QUESTION_IDENTITY_CHANGED,CONTROL_TYPE_CHANGED,QUESTION_MEANING_CHANGED,
  ANSWER_CHOICE_UNAVAILABLE,REQUIREDNESS_CHANGED,NEW_REQUIRED_QUESTION,REQUIRED_ATTESTATION_ADDED,
  OPTIONAL_QUESTION_MISSING,OPTIONAL_QUESTION_ADDED,DOCUMENT_CONTROL_MISSING,DOCUMENT_FORMAT_UNSUPPORTED,
  FORM_DESTINATION_CHANGED,PROVIDER_CHALLENGE_REQUIRED,SESSION_EXPIRED,PROVIDER_FORM_UNAVAILABLE,
  INSPECTION_TIMEOUT,SUBMISSION_CAPABILITY_UNAVAILABLE,UNKNOWN_FORM_INCOMPATIBILITY
 }
 public enum Stage {FORM_INSPECTION,COMPATIBILITY_VALIDATION,FINAL_FORM_VALIDATION}
 public enum Format {PDF,DOCX,ANY,OTHER}
 public enum ItemKind {QUESTION,DOCUMENT,FORM}
 public enum Control {TEXT,NUMBER,BOOLEAN,SINGLE_SELECT,MULTI_SELECT,FILE,NONE,UNKNOWN}
 public record Diagnostic(@Min(1) @Max(1) int schemaVersion,@NotNull Stage stage,@NotNull Category category,
  ObservationDiagnosticDtos.Category providerObservationCode,@NotNull ItemKind itemKind,@Pattern(regexp="^[0-9a-f]{64}$") String requirementIdentityHash,
  @NotNull Control expectedControlType,@NotNull Control observedControlType,
  Boolean expectedRequired,Boolean observedRequired,@Min(0) @Max(2000) Integer expectedOptionCount,
  @Min(0) @Max(2000) Integer observedOptionCount,@Pattern(regexp="^[0-9a-f]{64}$") String expectedSemanticHash,
  @Pattern(regexp="^[0-9a-f]{64}$") String observedSemanticHash,boolean material,
  boolean applicantInputRequired,boolean readOnlyReinspectionSupported,Format expectedFormat,@NotNull @Size(max=4) List<@NotNull Format> observedFormats) {}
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
  String safetyContractVersion,int maximumDurationMs,boolean readOnly,boolean restoreAuthorized,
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
   case REQUIRED_QUESTION_MISSING,QUESTION_IDENTITY_CHANGED,CONTROL_TYPE_CHANGED,QUESTION_MEANING_CHANGED,
    ANSWER_CHOICE_UNAVAILABLE,REQUIREDNESS_CHANGED,NEW_REQUIRED_QUESTION,REQUIRED_ATTESTATION_ADDED,OPTIONAL_QUESTION_MISSING->"The employer changed an application question. Review the updated question before continuing.";
   case PROVIDER_CHALLENGE_REQUIRED->"The employer requires human verification. Your application is saved.";
   case FORM_DESTINATION_CHANGED->"The employer application destination changed. Review the application before continuing.";
   default->"CareerOS couldn't verify the employer's form. Your application is saved.";
  };
 }
}

package com.chengukargbo.careeros.preparation;
import java.time.OffsetDateTime;
import jakarta.validation.constraints.*;
public final class ObservationDiagnosticDtos {
 private ObservationDiagnosticDtos() {}
 public enum Phase {FORM_DISCOVERY,SCHEMA_CAPTURE,CONTROL_COLLECTION,CONTROL_NORMALIZATION,CONTRACT_VALIDATION,SNAPSHOT_PERSISTENCE}
 public enum Provider {ASHBY,GREENHOUSE,GENERIC_HTML,CORPORATE_TOOLS,UNKNOWN}
 public enum Category {ASHBY_FORM_ENTRY_NOT_FOUND,ASHBY_FORM_NOT_OPENED,ASHBY_APPLICATION_ROOT_NOT_FOUND,ASHBY_STABLE_FIELD_ID_MISSING,ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING,ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS,ASHBY_UNSUPPORTED_LAYOUT,ASHBY_REQUIREDNESS_UNDETERMINED,ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED,ASHBY_SURVEY_IDENTITY_AMBIGUOUS,ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED,ASHBY_SURVEY_CONDITIONAL_UNSUPPORTED,ASHBY_SURVEY_EXTRACTION_INCOMPLETE, ASHBY_OBSERVATION_PERSIST_FAILED,CUSTOM_VALIDATION_UNSUPPORTED,CUSTOM_REQUIREDNESS_UNRESOLVED,CUSTOM_FIELD_IDENTITY_MISSING,CUSTOM_FIELD_IDENTITY_AMBIGUOUS,CUSTOM_OPTION_IDENTITY_MISSING,CUSTOM_OPTION_IDENTITY_AMBIGUOUS,APPLICATION_FORM_NOT_FOUND,APPLICATION_FORM_AMBIGUOUS,NAVIGATION_FAILED,NAVIGATION_TIMEOUT,BROWSER_DISCONNECTED,DESTINATION_RESTRICTED,APPLICATION_DESTINATION_IDENTITY_UNVERIFIED,APPLICATION_NAVIGATION_LIMIT,APPLICATION_LISTING_CLOSED,APPLICATION_APPLY_ACTION_UNVERIFIED,APPLICATION_SIGN_IN_REQUIRED,APPLICATION_SEARCH_RESULTS,APPLICATION_VERIFICATION_REQUIRED,OBSERVATION_INTERNAL_ERROR,OBSERVATION_PERSISTENCE_FAILED,WORKER_EXITED,WORKER_START_FAILED,FAILURE_REPORTING_FAILED}
 public enum ExceptionType {Error,TypeError,TimeoutError,Unknown}
 public enum Reason {DATABASE_DUPLICATE_ID,DATABASE_CHECK_REJECTED,DATABASE_MISSING_REQUIRED_COLUMN,DATABASE_VALUE_TOO_LONG,DATABASE_CONSTRAINT_REJECTED,DATABASE_UNAVAILABLE,BACKEND_VALIDATION_REJECTED,UNEXPECTED_BACKEND_ERROR}
 /** HTTP partial-knowledge contract. Core flags describe cumulative observed facts and are
  * required even before their event occurs. Failure metadata is absent on progress.
  * An absent reportingFailed means no reporting failure has been asserted, not that
  * a reporting attempt succeeded. Normalization is explicit, never a JSON primitive default. */
 public record Request(@NotNull Provider provider,@NotNull Phase phase,@NotNull Phase operation,
  @NotNull Boolean formDiscovered,@NotNull Boolean collectionBegan,@Min(0) @Max(2000) Integer controlCount,
  @NotNull Boolean normalizationBegan,@NotNull Boolean persistenceBegan,
  @NotNull Boolean persistenceCompleted,@NotNull Boolean providerMutated,
  @NotNull OffsetDateTime observedAt,Category category,ExceptionType exceptionType,
  @Min(100) @Max(599) Integer httpStatus,Boolean reportingFailed,Reason reason,
  @Min(100) @Max(599) Integer reportingHttpStatus) {
  Evidence evidence(){return new Evidence(provider,phase,operation,formDiscovered,collectionBegan,
   controlCount,normalizationBegan,persistenceBegan,persistenceCompleted,providerMutated,
   observedAt,category,exceptionType,httpStatus,Boolean.TRUE.equals(reportingFailed),reason,reportingHttpStatus);}
 }
 public record Evidence(@NotNull Provider provider,@NotNull Phase phase,@NotNull Phase operation,
  boolean formDiscovered,boolean collectionBegan,@Min(0) @Max(2000) Integer controlCount,
  boolean normalizationBegan,boolean persistenceBegan,boolean persistenceCompleted,boolean providerMutated,
  @NotNull OffsetDateTime observedAt,Category category,ExceptionType exceptionType,
  @Min(100) @Max(599) Integer httpStatus,boolean reportingFailed,Reason reason,@Min(100) @Max(599) Integer reportingHttpStatus) {
  public Evidence(Provider provider,Phase phase,Phase operation,boolean formDiscovered,boolean collectionBegan,Integer controlCount,boolean normalizationBegan,boolean persistenceBegan,boolean persistenceCompleted,boolean providerMutated,OffsetDateTime observedAt,Category category,ExceptionType exceptionType,Integer httpStatus,boolean reportingFailed){this(provider,phase,operation,formDiscovered,collectionBegan,controlCount,normalizationBegan,persistenceBegan,persistenceCompleted,providerMutated,observedAt,category,exceptionType,httpStatus,reportingFailed,null,null);}
 }
}

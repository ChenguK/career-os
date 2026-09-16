package com.chengukargbo.careeros.preparation;
import java.time.OffsetDateTime;
import jakarta.validation.constraints.*;
public final class ObservationDiagnosticDtos {
 private ObservationDiagnosticDtos() {}
 public enum Phase {FORM_DISCOVERY,SCHEMA_CAPTURE,CONTROL_COLLECTION,CONTROL_NORMALIZATION,CONTRACT_VALIDATION,SNAPSHOT_PERSISTENCE}
 public enum Provider {ASHBY,GREENHOUSE,GENERIC_HTML,CORPORATE_TOOLS,UNKNOWN}
 public enum Category {ASHBY_FORM_ENTRY_NOT_FOUND,ASHBY_FORM_NOT_OPENED,ASHBY_APPLICATION_ROOT_NOT_FOUND,ASHBY_STABLE_FIELD_ID_MISSING,ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING,ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS,ASHBY_UNSUPPORTED_LAYOUT,ASHBY_OBSERVATION_PERSIST_FAILED,CUSTOM_VALIDATION_UNSUPPORTED,CUSTOM_REQUIREDNESS_UNRESOLVED,CUSTOM_FIELD_IDENTITY_MISSING,CUSTOM_FIELD_IDENTITY_AMBIGUOUS,CUSTOM_OPTION_IDENTITY_MISSING,CUSTOM_OPTION_IDENTITY_AMBIGUOUS,APPLICATION_FORM_NOT_FOUND,APPLICATION_FORM_AMBIGUOUS,OBSERVATION_INTERNAL_ERROR,OBSERVATION_PERSISTENCE_FAILED,WORKER_EXITED,WORKER_START_FAILED,FAILURE_REPORTING_FAILED}
 public enum ExceptionType {Error,TypeError,TimeoutError,Unknown}
 public enum Reason {DATABASE_DUPLICATE_ID,DATABASE_CHECK_REJECTED,DATABASE_MISSING_REQUIRED_COLUMN,DATABASE_VALUE_TOO_LONG,DATABASE_CONSTRAINT_REJECTED,DATABASE_UNAVAILABLE,BACKEND_VALIDATION_REJECTED,UNEXPECTED_BACKEND_ERROR}
 public record Evidence(@NotNull Provider provider,@NotNull Phase phase,@NotNull Phase operation,
  boolean formDiscovered,boolean collectionBegan,@Min(0) @Max(2000) Integer controlCount,
  boolean normalizationBegan,boolean persistenceBegan,boolean persistenceCompleted,boolean providerMutated,
  @NotNull OffsetDateTime observedAt,Category category,ExceptionType exceptionType,
  @Min(100) @Max(599) Integer httpStatus,boolean reportingFailed,Reason reason,@Min(100) @Max(599) Integer reportingHttpStatus) {
  public Evidence(Provider provider,Phase phase,Phase operation,boolean formDiscovered,boolean collectionBegan,Integer controlCount,boolean normalizationBegan,boolean persistenceBegan,boolean persistenceCompleted,boolean providerMutated,OffsetDateTime observedAt,Category category,ExceptionType exceptionType,Integer httpStatus,boolean reportingFailed){this(provider,phase,operation,formDiscovered,collectionBegan,controlCount,normalizationBegan,persistenceBegan,persistenceCompleted,providerMutated,observedAt,category,exceptionType,httpStatus,reportingFailed,null,null);}
 }
}

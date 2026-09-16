package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;import java.sql.SQLException;
import org.junit.jupiter.api.Test;import static com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.*;
class ObservationBackendFailureTest {
 @Test void sqlStateGivesBoundedOriginalCauseWithoutApplicantValues(){
  assertThat(ObservationBackendFailure.reason(new RuntimeException(new SQLException("private answer","22001")))).isEqualTo(Reason.DATABASE_VALUE_TOO_LONG);
  assertThat(ObservationBackendFailure.reason(new RuntimeException(new SQLException("private answer","23505")))).isEqualTo(Reason.DATABASE_DUPLICATE_ID);
  assertThat(ObservationBackendFailure.reason(new RuntimeException("private answer"))).isEqualTo(Reason.UNEXPECTED_BACKEND_ERROR);
 }
}

package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.nio.file.*;import java.time.OffsetDateTime;import org.junit.jupiter.api.Test;import org.junit.jupiter.api.io.TempDir;
import static com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.*;
class ObservationFailureSpoolTest {
 @TempDir Path directory;
 Evidence evidence(){return new Evidence(Provider.CORPORATE_TOOLS,Phase.CONTROL_COLLECTION,Phase.CONTROL_COLLECTION,true,true,3,false,false,false,false,OffsetDateTime.now(),Category.CUSTOM_FIELD_IDENTITY_MISSING,ExceptionType.Error,null,true);}
 @Test void diskRetainsOriginalAcrossDatabaseOutageAndReplayDoesNotRunAProvider()throws Exception{
  var service=mock(ObservationDiagnosticService.class);var spool=new ObservationFailureSpool(service,directory.toString());var e=evidence();var file=spool.retain(12L,7L,e);
  assertThat(Files.readString(file)).contains("CUSTOM_FIELD_IDENTITY_MISSING","CONTROL_COLLECTION").doesNotContain("stack","applicant answer");
  assertThat(Files.getPosixFilePermissions(file)).isEqualTo(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
  doThrow(new RuntimeException("database unavailable")).when(service).workerExited(eq(12L),eq(7L),any());
  Thread thread=Thread.ofVirtual().start(()->spool.replay(file));verify(service,timeout(1000)).workerExited(eq(12L),eq(7L),any());thread.interrupt();thread.join(1000);assertThat(Files.exists(file)).isTrue();
  doNothing().when(service).workerExited(eq(12L),eq(7L),any());spool.replay(file);assertThat(Files.exists(file)).isFalse();
 }
 @Test void unsafeOrOversizedEvidenceCannotBeReplayed()throws Exception{
  var service=mock(ObservationDiagnosticService.class);var spool=new ObservationFailureSpool(service,directory.toString());var file=directory.resolve("12-7.json");
  Files.writeString(file,"x".repeat(9000));spool.replay(file);verifyNoInteractions(service);assertThat(Files.exists(file)).isTrue();
 }
 @Test void firstRetainedPrimaryCannotBeOverwritten()throws Exception{
  var service=mock(ObservationDiagnosticService.class);var spool=new ObservationFailureSpool(service,directory.toString());var first=spool.retain(12L,7L,evidence());var original=Files.readString(first);
  spool.retain(12L,7L,new Evidence(Provider.UNKNOWN,Phase.FORM_DISCOVERY,Phase.FORM_DISCOVERY,false,false,null,false,false,false,false,OffsetDateTime.now(),Category.WORKER_EXITED,ExceptionType.Unknown,null,false));assertThat(Files.readString(first)).isEqualTo(original);
 }
}

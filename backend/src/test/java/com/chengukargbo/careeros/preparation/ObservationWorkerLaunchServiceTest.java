package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.io.*;import java.nio.charset.StandardCharsets;import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;import tools.jackson.databind.ObjectMapper;
import static com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.*;
class ObservationWorkerLaunchServiceTest {
 private Evidence evidence(){return new Evidence(Provider.CORPORATE_TOOLS,Phase.SCHEMA_CAPTURE,Phase.SCHEMA_CAPTURE,true,false,null,false,false,false,false,OffsetDateTime.now(),Category.CUSTOM_VALIDATION_UNSUPPORTED,ExceptionType.Error,null,true);}
 @Test void capturesBoundedPrimaryInsteadOfOtherWorkerOutput()throws Exception{
  var e=evidence();var text="Untrusted applicant answer ignored\nCAREEROS_OBSERVATION_FAILURE:"+new ObjectMapper().writeValueAsString(e)+"\n";
  assertThat(ObservationWorkerLaunchService.readFailure(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)))).usingRecursiveComparison().withComparatorForType(java.util.Comparator.comparing(OffsetDateTime::toInstant),OffsetDateTime.class).isEqualTo(e);
 }
 @Test void oversizedAndMalformedLinesCannotBecomeEvidence()throws Exception{
  var text="CAREEROS_OBSERVATION_FAILURE:"+"x".repeat(9000)+"\nCAREEROS_OBSERVATION_FAILURE:{\"provider\":\"applicant answer\"}\n";
  assertThat(ObservationWorkerLaunchService.readFailure(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)))).isNull();
 }
 @Test void unexpectedExitIsForwardedToOwningSessionWithoutInventingCause()throws Exception{
  var diagnostics=mock(ObservationDiagnosticService.class);var service=new ObservationWorkerLaunchService(diagnostics,null,null,null,"node",".");var process=mock(Process.class);
  when(process.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[0]));when(process.waitFor()).thenReturn(1);
  service.supervise(12L,7L,process);verify(diagnostics).workerExited(12L,7L,null);
 }
 @Test void detailedPrimarySurvivesProcessExit()throws Exception{
  var diagnostics=mock(ObservationDiagnosticService.class);var service=new ObservationWorkerLaunchService(diagnostics,null,null,null,"node",".");var process=mock(Process.class);var e=evidence();
  when(process.getInputStream()).thenReturn(new ByteArrayInputStream(("CAREEROS_OBSERVATION_FAILURE:"+new ObjectMapper().writeValueAsString(e)+"\n").getBytes(StandardCharsets.UTF_8)));
  service.supervise(12L,7L,process);var captured=org.mockito.ArgumentCaptor.forClass(Evidence.class);verify(diagnostics).workerExited(eq(12L),eq(7L),captured.capture());assertThat(captured.getValue()).usingRecursiveComparison().withComparatorForType(java.util.Comparator.comparing(OffsetDateTime::toInstant),OffsetDateTime.class).isEqualTo(e);
 }
 @Test void latestSafeProgressSurvivesUnexpectedExit()throws Exception{
  var progress=new Evidence(Provider.CORPORATE_TOOLS,Phase.CONTROL_COLLECTION,Phase.CONTROL_COLLECTION,true,true,3,false,false,false,false,OffsetDateTime.now(),null,null,null,false);
  var output=ObservationWorkerLaunchService.readOutput(new ByteArrayInputStream(("CAREEROS_OBSERVATION_PROGRESS:"+new ObjectMapper().writeValueAsString(progress)+"\n").getBytes(StandardCharsets.UTF_8)));
  assertThat(ObservationWorkerLaunchService.fallback(output.progress())).satisfies(e->{assertThat(e.category()).isEqualTo(Category.WORKER_EXITED);assertThat(e.phase()).isEqualTo(Phase.CONTROL_COLLECTION);assertThat(e.controlCount()).isEqualTo(3);});
 }
 @Test void secondaryAndDuplicatePrimaryLinesCannotReplaceTheOriginal()throws Exception{
  var first=evidence();var secondary=ObservationWorkerLaunchService.fallback(null);var json=new ObjectMapper();
  var text="CAREEROS_OBSERVATION_FAILURE:"+json.writeValueAsString(first)+"\nCAREEROS_OBSERVATION_FAILURE:"+json.writeValueAsString(secondary)+"\n";
  assertThat(ObservationWorkerLaunchService.readFailure(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))).category()).isEqualTo(first.category());
 }
}

package com.chengukargbo.careeros.humanreview;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.preparation.RestorationFailureProjectionService;

class SupervisedBrowserSessionServiceTest{
 @Test void workerExitFailsOnlyTheMatchingActivePreparationLifecycle(){var repository=mock(SupervisedBrowserSessionRepository.class);var session=new SupervisedBrowserSession(7L,19L);when(repository.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(7L)).thenReturn(Optional.of(session));when(repository.findByOpaqueIdForUpdate(session.getOpaqueId())).thenReturn(Optional.of(session));var service=service(repository);
  service.failActive(7L,19L);
  assertThat(session.getState()).isEqualTo(SupervisedBrowserSession.State.FAILED);assertThat(session.getEndedAt()).isNotNull();assertThat(session.getTerminalClassification()).isEqualTo("WORKER_PROCESS_EXITED");verify(repository).saveAndFlush(session);
 }
 @Test void doesNotCloseAnActiveLifecycleOwnedByAnotherPreparation(){var repository=mock(SupervisedBrowserSessionRepository.class);var session=new SupervisedBrowserSession(7L,20L);when(repository.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(7L)).thenReturn(Optional.of(session));when(repository.findByOpaqueIdForUpdate(session.getOpaqueId())).thenReturn(Optional.of(session));var service=service(repository);
  service.failActive(7L,19L);
 assertThat(session.getState()).isEqualTo(SupervisedBrowserSession.State.INITIALIZED);assertThat(session.getEndedAt()).isNull();verify(repository,never()).saveAndFlush(any());
 }
 @Test void heartbeatPreservesAnUntimedHumanWait(){var repository=mock(SupervisedBrowserSessionRepository.class);var session=new SupervisedBrowserSession(7L,19L);session.state(SupervisedBrowserSession.State.WAITING_FOR_HUMAN);when(repository.findByOpaqueIdForUpdate(session.getOpaqueId())).thenReturn(Optional.of(session));var before=session.getLastSeenAt();var view=service(repository).heartbeat(session.getOpaqueId());assertThat(view.state()).isEqualTo("WAITING_FOR_HUMAN");assertThat(view.active()).isTrue();assertThat(session.getLastSeenAt()).isAfterOrEqualTo(before);assertThat(session.getEndedAt()).isNull();}
 @Test void durableTerminalDiagnosticIsImmutable(){var repository=mock(SupervisedBrowserSessionRepository.class);var session=new SupervisedBrowserSession(7L,19L);when(repository.findByOpaqueIdForUpdate(session.getOpaqueId())).thenReturn(Optional.of(session));var service=service(repository);service.terminal(session.getOpaqueId(),"FAILED","BROWSER_UNEXPECTEDLY_CLOSED","Supervised browser disconnected during human wait");service.terminal(session.getOpaqueId(),"FAILED","UNKNOWN_TERMINAL_FAILURE","later callback");assertThat(session.getTerminalClassification()).isEqualTo("BROWSER_UNEXPECTEDLY_CLOSED");assertThat(session.getTerminalMessage()).contains("disconnected");}
 @Test void observationExitDoesNotRetireAnExecutionBrowserUsingTheSamePreparation(){
  var repository=mock(SupervisedBrowserSessionRepository.class);
  var session=new SupervisedBrowserSession(7L,19L);
  session.state(SupervisedBrowserSession.State.ACTIVE);
  when(repository.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(7L)).thenReturn(Optional.of(session));
  service(repository).failObservationAssistance(7L,19L,"INSPECTION_WORKER_EXITED","Inspection finished");
  assertThat(session.getState()).isEqualTo(SupervisedBrowserSession.State.ACTIVE);
  assertThat(session.getEndedAt()).isNull();
 }
 private SupervisedBrowserSessionService service(SupervisedBrowserSessionRepository repository){return new SupervisedBrowserSessionService(repository,mock(ApplicationRepository.class),mock(HumanReviewTaskRepository.class),mock(RestorationFailureProjectionService.class),mock(ProviderFinalizationObservationRepository.class),new ObjectMapper());}
}

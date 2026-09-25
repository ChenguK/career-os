package com.chengukargbo.careeros.humanreview;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.preparation.RestorationFailureProjectionService;

class SupervisedBrowserSessionServiceTest{
 @Test void workerExitFailsOnlyTheMatchingActivePreparationLifecycle(){var repository=mock(SupervisedBrowserSessionRepository.class);var session=new SupervisedBrowserSession(7L,19L);when(repository.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(7L)).thenReturn(Optional.of(session));var service=service(repository);
  service.failActive(7L,19L);
  assertThat(session.getState()).isEqualTo(SupervisedBrowserSession.State.FAILED);assertThat(session.getEndedAt()).isNotNull();verify(repository).saveAndFlush(session);
 }
 @Test void doesNotCloseAnActiveLifecycleOwnedByAnotherPreparation(){var repository=mock(SupervisedBrowserSessionRepository.class);var session=new SupervisedBrowserSession(7L,20L);when(repository.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(7L)).thenReturn(Optional.of(session));var service=service(repository);
  service.failActive(7L,19L);
  assertThat(session.getState()).isEqualTo(SupervisedBrowserSession.State.INITIALIZED);assertThat(session.getEndedAt()).isNull();verify(repository,never()).saveAndFlush(any());
 }
 private SupervisedBrowserSessionService service(SupervisedBrowserSessionRepository repository){return new SupervisedBrowserSessionService(repository,mock(ApplicationRepository.class),mock(HumanReviewTaskRepository.class),mock(RestorationFailureProjectionService.class),mock(ProviderFinalizationObservationRepository.class),new ObjectMapper());}
}

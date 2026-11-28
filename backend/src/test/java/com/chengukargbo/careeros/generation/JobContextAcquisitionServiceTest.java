package com.chengukargbo.careeros.generation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.jobs.JobOpportunity;

class JobContextAcquisitionServiceTest {
 @Test void missingOfficialPostingReturnsContextRecoveryInsteadOfFailingApplicationStart(){
  var applications=mock(ApplicationRepository.class);
  var contexts=mock(ApplicationGenerationContextService.class);
  var observations=mock(JobContextObservationRepository.class);
  var source=mock(OfficialJobPostingSource.class);
  var app=mock(Application.class);
  var job=mock(JobOpportunity.class);
  String url="https://job-boards.greenhouse.io/fixture/jobs/123";
  when(applications.findWithJobOpportunityById(1L)).thenReturn(Optional.of(app));
  when(app.getJobOpportunity()).thenReturn(job);
  when(job.getApplicationUrl()).thenReturn(url);
  when(source.supports(URI.create(url))).thenReturn(true);
  when(source.retrieve(URI.create(url))).thenThrow(new PublicPostingHttp.PostingUnavailable());
  var service=new JobContextAcquisitionService(applications,contexts,observations,List.of(source));
  assertThat(service.ensure(1L).state()).isEqualTo("UNAVAILABLE");
  verify(contexts,never()).recordOfficial(anyLong(),any());
 }
 @Test void existingDescriptionDoesNotRequestAReplacementPosting(){
  var applications=mock(ApplicationRepository.class);
  var contexts=mock(ApplicationGenerationContextService.class);
  var observations=mock(JobContextObservationRepository.class);
  var source=mock(OfficialJobPostingSource.class);
  var app=mock(Application.class);
  var job=mock(JobOpportunity.class);
  when(applications.findWithJobOpportunityById(1L)).thenReturn(Optional.of(app));
  when(app.getJobOpportunity()).thenReturn(job);
  when(contexts.currentJobFingerprint(1L)).thenReturn("saved-context");
  when(job.getJobDescription()).thenReturn("Applicant-maintained job description");
  var result=new JobContextAcquisitionService(applications,contexts,observations,List.of(source)).ensure(1L);
  assertThat(result.state()).isEqualTo("AVAILABLE");
  assertThat(result.fullText()).isEqualTo("Applicant-maintained job description");
  verifyNoInteractions(source);
 }
}

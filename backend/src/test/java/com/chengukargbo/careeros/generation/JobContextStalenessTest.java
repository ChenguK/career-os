package com.chengukargbo.careeros.generation;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.util.*;import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.*;import com.chengukargbo.careeros.jobs.*;import com.chengukargbo.careeros.companies.Company;
import tools.jackson.databind.ObjectMapper;
class JobContextStalenessTest {
 @Test void changedJobIdentityRoleOrCompanyInvalidatesCachedContext() throws Exception {
  var apps=mock(ApplicationRepository.class);var observations=mock(JobContextObservationRepository.class);var app=mock(Application.class);var job=mock(JobOpportunity.class);var company=mock(Company.class);
  when(apps.findById(1L)).thenReturn(Optional.of(app));when(app.getJobOpportunity()).thenReturn(job);when(job.getId()).thenReturn(2L);when(job.getPositionTitle()).thenReturn("Engineer");when(job.getCompany()).thenReturn(company);when(company.getName()).thenReturn("Example Co");
  var json=new ObjectMapper();var bounded=new ApplicationGenerationContext.BoundedJobContext("Example Co","Engineer",List.of("Build software"),List.of(),List.of("Java"),List.of(),2L);
  when(observations.findFirstByApplicationIdOrderByObservedAtDesc(1L)).thenReturn(Optional.of(new JobContextObservation(1L,"a".repeat(64),"1.0",json.writeValueAsString(bounded))));
  var service=new ApplicationGenerationContextService(apps,null,null,null,null,observations,json,null);
  assertThat(service.currentJobFingerprint(1L)).isEqualTo("a".repeat(64));when(job.getId()).thenReturn(3L);assertThat(service.currentJobFingerprint(1L)).isNull();when(job.getId()).thenReturn(2L);when(job.getPositionTitle()).thenReturn("Different role");assertThat(service.currentJobFingerprint(1L)).isNull();when(job.getPositionTitle()).thenReturn("Engineer");when(company.getName()).thenReturn("Different company");assertThat(service.currentJobFingerprint(1L)).isNull();
 }
}

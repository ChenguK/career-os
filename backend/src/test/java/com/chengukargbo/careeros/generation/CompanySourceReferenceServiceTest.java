package com.chengukargbo.careeros.generation;

import static org.assertj.core.api.Assertions.*;import static org.mockito.ArgumentMatchers.*;import static org.mockito.Mockito.*;
import java.util.*;import org.junit.jupiter.api.*;
import com.chengukargbo.careeros.applications.*;import com.chengukargbo.careeros.jobs.JobOpportunity;

class CompanySourceReferenceServiceTest {
 private final CompanySourceReferenceRepository refs=mock(CompanySourceReferenceRepository.class);private final ApplicationRepository apps=mock(ApplicationRepository.class);private final CompanySourceReferenceService service=new CompanySourceReferenceService(refs,apps);
 @BeforeEach void setUp(){var app=mock(Application.class);var job=mock(JobOpportunity.class);when(app.getJobOpportunity()).thenReturn(job);when(job.getApplicationUrl()).thenReturn("https://www.example.com/jobs/apply/123");when(apps.findById(1L)).thenReturn(Optional.of(app));when(refs.save(any())).thenAnswer(invocation->invocation.getArgument(0));}
 @Test void acceptsHttpsOfficialHostWithNormalizedWww(){var saved=service.capture(1L,new CompanySourceReferenceService.Capture("https://example.com/company/principles",List.of(new CompanySourceReferenceService.Item("COMPANY_PRINCIPLE","Clarity","The employer describes clarity as reducing friction."))));assertThat(saved).hasSize(1);assertThat(saved.getFirst().getSourceIdentity()).isEqualTo("https://example.com/company/principles");assertThat(saved.getFirst().getSourceFingerprint()).hasSize(64);}
 @Test void rejectsHttpAndForeignHosts(){assertThatThrownBy(()->service.capture(1L,new CompanySourceReferenceService.Capture("http://example.com/principles",List.of(item())))).hasMessageContaining("does not match");assertThatThrownBy(()->service.capture(1L,new CompanySourceReferenceService.Capture("https://other.example/principles",List.of(item())))).hasMessageContaining("does not match");}
 @Test void duplicateFingerprintIsIdempotent(){when(refs.existsByApplicationIdAndCategoryAndTitleAndSourceFingerprint(eq(1L),eq("COMPANY_PRINCIPLE"),eq("Principle"),anyString())).thenReturn(true);assertThat(service.capture(1L,new CompanySourceReferenceService.Capture("https://example.com/principles",List.of(item())))).isEmpty();verify(refs,never()).save(any());}
 @Test void applicationIdentityIsIsolated(){assertThatThrownBy(()->service.capture(2L,new CompanySourceReferenceService.Capture("https://example.com/principles",List.of(item())))).hasMessageContaining("Application not found");}
 private static CompanySourceReferenceService.Item item(){return new CompanySourceReferenceService.Item("COMPANY_PRINCIPLE","Principle","A bounded factual description.");}
}

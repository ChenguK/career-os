package com.chengukargbo.careeros.generation;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.time.OffsetDateTime;import java.util.*;import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.answers.*;import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.companies.Company;import com.chengukargbo.careeros.jobs.*;
import com.chengukargbo.careeros.materials.*;import com.chengukargbo.careeros.profile.*;
import com.chengukargbo.careeros.resume.*;import org.mockito.ArgumentCaptor;import tools.jackson.databind.ObjectMapper;
class ApplicationGenerationContextServiceTest {
 @Test void combinesAuthoritiesAndPersistsOnlyBoundedJobLineage(){
  var applications=mock(ApplicationRepository.class);var profiles=mock(ApplicantProfileRepository.class);
  var answers=mock(ApprovedAnswerRepository.class);var resumes=mock(ResumeExtractionService.class);
  var observations=mock(JobContextObservationRepository.class);Application app=mock(Application.class);
  JobOpportunity job=mock(JobOpportunity.class);Company company=mock(Company.class);
  CareerMaterial material=mock(CareerMaterial.class);ApplicantProfile profile=mock(ApplicantProfile.class);
  when(applications.findById(4L)).thenReturn(Optional.of(app));when(app.getJobOpportunity()).thenReturn(job);
  when(job.getCompany()).thenReturn(company);when(company.getName()).thenReturn("Fixture Co");
  when(job.getPositionTitle()).thenReturn("Platform Engineer");when(app.getResumeMaterial()).thenReturn(material);
  when(material.getMaterialType()).thenReturn(CareerMaterial.MaterialType.RESUME);when(material.isActive()).thenReturn(true);when(material.getApplicantProfile()).thenReturn(profile);
  when(material.getId()).thenReturn(9L);when(material.getContentSha256()).thenReturn("a".repeat(64));
  when(profiles.findByProfileKey("PRIMARY")).thenReturn(Optional.of(profile));when(profile.isVerified()).thenReturn(true);
  when(profile.getId()).thenReturn(2L);when(profile.getLastVerifiedAt()).thenReturn(OffsetDateTime.parse("2026-01-01T00:00:00Z"));
  when(profile.getCoverLetterInstructions()).thenReturn("Be direct.");
  var structure=new StructuredResume(null,null,List.of(new StructuredResume.Skill("Java",null,null)),List.of(),List.of(),List.of(),List.of());
  when(resumes.requireStructure(9L)).thenReturn(structure);when(answers.findAllByOrderByCanonicalKeyAsc()).thenReturn(List.of());
  String raw="Responsibilities\n- Build APIs with Java\nRequirements\n- PostgreSQL\nPRIVATE FULL BODY THAT MUST NOT PERSIST";
  var service=new ApplicationGenerationContextService(applications,profiles,answers,resumes,new GenerationWritingPolicy(),observations,new ObjectMapper());
  var context=service.build(4L,raw,"Why Fixture Co?");assertThat(context.companySpecific()).isTrue();
  assertThat(context.applicationScoped()).isTrue();assertThat(context.jobContext().technologies()).contains("Java","PostgreSQL");
  assertThat(context.generationRules()).anyMatch(v->v.contains("never invent"));
  ArgumentCaptor<JobContextObservation> saved=ArgumentCaptor.forClass(JobContextObservation.class);
  verify(observations).save(saved.capture());assertThat(saved.getValue().getBoundedContextJson()).doesNotContain("PRIVATE FULL BODY");
  org.springframework.transaction.support.TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
  try{var rendered=service.build(4L,raw,"Review question");assertThat(rendered.jobContext()).isNotNull();verify(observations,times(1)).save(any());}
  finally{org.springframework.transaction.support.TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);}
  var recovered=new JobContextObservation(4L,saved.getValue().getSourceFingerprint(),"1.1",saved.getValue().getBoundedContextJson());
  recovered.officialSource(new OfficialJobPostingSource.Posting(null,null,"Fixture Co","Responsibilities\nBuild APIs with Java\nRequirements\nPostgreSQL\nBenefits\nHealth coverage"));
  when(observations.findFirstByApplicationIdOrderByObservedAtDesc(4L)).thenReturn(Optional.of(recovered));
  var reused=service.build(4L,null,"Cover Letter");
  assertThat(reused.jobContext().responsibilities()).containsExactly("Build APIs with Java");
  assertThat(reused.jobContext().qualifications()).containsExactly("PostgreSQL");
  assertThat(recovered.getBoundedContextJson()).isEqualTo(saved.getValue().getBoundedContextJson());
  verify(observations,times(1)).save(any());
 }
 @Test void newWritingUsesCanonicalContactAuthorityAndPreservesOriginalResume(){
  var service=new ApplicationGenerationContextService(mock(ApplicationRepository.class),mock(ApplicantProfileRepository.class),mock(ApprovedAnswerRepository.class),mock(ResumeExtractionService.class),new GenerationWritingPolicy(),mock(JobContextObservationRepository.class),new ObjectMapper());
  var authority=mock(com.chengukargbo.careeros.preparation.PreparationAuthorityService.class);service.eligibility(authority);
  when(authority.resolve(anyString())).thenReturn(new com.chengukargbo.careeros.preparation.PreparationAuthorityService.Authority(com.chengukargbo.careeros.preparation.PreparationAuthorityService.Source.NO_TRUSTED_ANSWER,false,null));
  when(authority.resolve("email")).thenReturn(new com.chengukargbo.careeros.preparation.PreparationAuthorityService.Authority(com.chengukargbo.careeros.preparation.PreparationAuthorityService.Source.VERIFIED_APPLICANT_PROFILE,true,"current@example.invalid"));
  var original=new StructuredResume(new StructuredResume.Contact("Prior name","prior@example.invalid","prior phone","prior location",List.of("https://prior.invalid"),new StructuredResume.Provenance(1,2,"Contact")),"Unchanged verified summary",List.of(),List.of(),List.of(),List.of(),List.of());
  var current=service.canonicalContact(original);assertThat(current.contact().email()).isEqualTo("current@example.invalid");assertThat(current.contact().phone()).isNull();assertThat(current.summary()).isEqualTo(original.summary());assertThat(original.contact().email()).isEqualTo("prior@example.invalid");
  when(authority.resolve("email")).thenReturn(new com.chengukargbo.careeros.preparation.PreparationAuthorityService.Authority(com.chengukargbo.careeros.preparation.PreparationAuthorityService.Source.CONFLICTING_VERIFIED_VALUES,false,null));assertThatThrownBy(()->service.canonicalContact(original)).hasMessageContaining("Conflicting verified");
 }
}

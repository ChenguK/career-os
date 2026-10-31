package com.chengukargbo.careeros.humanreview;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.util.*;import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.*;import com.chengukargbo.careeros.materials.CareerMaterial;
import com.chengukargbo.careeros.generation.ApplicantResumeContextResolver;import com.chengukargbo.careeros.resume.*;
import tools.jackson.databind.ObjectMapper;
class SourceReferenceServiceTest {
 private final HumanReviewTaskRepository tasks=mock(HumanReviewTaskRepository.class);
 private final ApplicationRepository apps=mock(ApplicationRepository.class);
 private final ApplicantResumeContextResolver resolver=mock(ApplicantResumeContextResolver.class);
 private final ResumeExtractionService extractions=mock(ResumeExtractionService.class);
 private final ResumeExtractionRepository repository=mock(ResumeExtractionRepository.class);
 private final ObjectMapper json=new ObjectMapper();
 private final SourceReferenceService service=new SourceReferenceService(tasks,apps,resolver,extractions,repository,json);
 private HumanReviewTask task(String instruction){var task=mock(HumanReviewTask.class);when(task.getApplicationId()).thenReturn(1L);when(task.getExplanation()).thenReturn(instruction);when(tasks.findById(2L)).thenReturn(Optional.of(task));return task;}
 @Test void opaqueQuestionDoesNotReadUnrelatedResumeOrJobEvidence(){task("name:cards[uuid][field0]");assertThat(service.get(1L,2L).references()).isEmpty();verifyNoInteractions(apps,resolver,extractions,repository);}
 @Test void locationQuestionUsesOnlyVerifiedComponentEvidence(){task("Current location");var authority=mock(com.chengukargbo.careeros.preparation.PreparationAuthorityService.class);service.factualEvidence(mock(com.chengukargbo.careeros.preparation.ApplicantFactResolutionService.class),authority);when(authority.resolve("city_state","Current location")).thenReturn(new com.chengukargbo.careeros.preparation.PreparationAuthorityService.Authority(com.chengukargbo.careeros.preparation.PreparationAuthorityService.Source.DERIVED_VERIFIED_VALUE,true,"Reading, Pennsylvania",List.of(new com.chengukargbo.careeros.preparation.PreparationAuthorityService.FactComponent("city","Reading","VERIFIED_APPLICANT_PROFILE","1:version"),new com.chengukargbo.careeros.preparation.PreparationAuthorityService.FactComponent("state_region","PA","VERIFIED_APPLICANT_PROFILE","1:version"))));assertThat(service.get(1L,2L).references()).extracting(SourceReferenceService.Reference::title).containsExactly("city","state_region");verifyNoInteractions(apps,resolver,extractions,repository);}
 @Test void explicitAllAiProhibitionIsClassifiedWithoutProhibitingSourcedCoaching(){assertThat(SourceReferenceService.prohibitsAllAssistance("Any AI use is prohibited.")).isTrue();}
 @Test void wrongApplicationFailsBeforeReadingReferences(){task("Question");assertThatThrownBy(()->service.get(9L,2L)).hasMessageContaining("does not belong");verifyNoInteractions(apps,resolver,extractions,repository);}
 @Test void sourceExcerptIsExactOriginalTextAndBoundToArtifactAndExtraction() throws Exception {
  task("Write the cover letter without any AI assistance.");var app=mock(Application.class);var material=mock(CareerMaterial.class);when(apps.findById(1L)).thenReturn(Optional.of(app));when(resolver.resolve(app)).thenReturn(material);when(material.getId()).thenReturn(3L);
  String text="Experience\nEmployer | Engineer\n- Original bullet with no rewritten prose\nOther source text";
  var provenance=new StructuredResume.Provenance(2,3,"EXPERIENCE");var resume=new StructuredResume(null,null,List.of(),List.of(new StructuredResume.Employment("Employer","Engineer",null,null,null,false,List.of(),List.of(),List.of(),provenance)),List.of(),List.of(),List.of());
  var view=new ResumeExtractionService.View(4L,3L,"a".repeat(64),"1.1","CURRENT",json.writeValueAsString(resume),null);when(extractions.current(3L)).thenReturn(view);when(repository.findById(4L)).thenReturn(Optional.of(new ResumeExtraction(3L,"a".repeat(64),null,"1.1",text,view.structuredJson())));
  var packet=service.get(1L,2L);assertThat(packet.allAiAssistanceProhibited()).isTrue();assertThat(packet.references()).hasSize(1);var ref=packet.references().getFirst();assertThat(ref.text()).isEqualTo("Employer | Engineer\n- Original bullet with no rewritten prose");assertThat(ref.materialId()).isEqualTo(3L);assertThat(ref.extractionId()).isEqualTo(4L);assertThat(ref.digest()).isEqualTo("a".repeat(64));
 }
}

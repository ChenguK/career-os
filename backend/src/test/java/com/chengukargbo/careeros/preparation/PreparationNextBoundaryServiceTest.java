package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class PreparationNextBoundaryServiceTest {
 @Test void rejectedApplicationIsTerminalBeforeEligibilityAndUsesApplicantCapitalization(){
  var service=new PreparationNextBoundaryService(mock(ApplicationPreparationWorkflowService.class),mock(AtsPreparationPlanService.class));var jdbc=mock(JdbcTemplate.class);service.setJdbc(jdbc);when(jdbc.queryForMap(anyString(),eq(8L))).thenReturn(java.util.Map.of("status","REJECTED"));
  var authority=mock(PreparationAuthorityService.class);service.authority(authority);
  assertThat(service.get(8L)).satisfies(b->{assertThat(b.kind()).isEqualTo("TERMINAL");assertThat(b.compactStatus()).isEqualTo("Rejected");assertThat(b.actionableUserWork()).isFalse();});verifyNoInteractions(authority);
 }
 @Test void selectedDocumentsAreNotMisreportedAsMissingWhenProviderUploadStillNeedsAuthority(){var workflow=mock(ApplicationPreparationWorkflowService.class);var plans=mock(AtsPreparationPlanService.class);when(workflow.get(8L)).thenReturn(new PreparationWorkflowDtos.RunView(8L,"Employer","Engineer",PreparationWorkflowDtos.WorkflowState.WAITING_FOR_MATERIAL,8,8,0,0,2,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED,List.of(),List.of(),List.of(),null));var item=new AtsPreparationPlanDtos.Item(AtsPreparationPlanDtos.ItemKind.UPLOAD,"resume","Resume",true,"UPLOAD_RESUME",null,null,"APPLICATION_SELECTION",AtsPreparationPlanDtos.ItemStatus.READY,false,null,1L,"resume.pdf",null,0);when(plans.get(8L)).thenReturn(new AtsPreparationPlanDtos.Response(8L,null,null,List.of(item),null));var boundary=new PreparationNextBoundaryService(workflow,plans).get(8L);assertThat(boundary.kind()).isEqualTo("MATERIAL_UPLOAD_AUTHORITY");assertThat(boundary.compactStatus()).isEqualTo("Needs You: Application Review");assertThat(boundary.owner()).isEqualTo("USER");assertThat(boundary.batchPolicy()).isEqualTo("PAUSE");}
 @Test void missingCoverLetterIsCareerOsOwnedUntilFirstDraftExists(){
  var workflow=mock(ApplicationPreparationWorkflowService.class);var plans=mock(AtsPreparationPlanService.class);var jdbc=mock(JdbcTemplate.class);
  var run=new PreparationWorkflowDtos.RunView(8L,"Employer","Engineer",PreparationWorkflowDtos.WorkflowState.WAITING_FOR_MATERIAL,8,7,0,0,1,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,List.of(),List.of(),List.of(),null);
  when(workflow.get(8L)).thenReturn(run);
  var item=new AtsPreparationPlanDtos.Item(AtsPreparationPlanDtos.ItemKind.UPLOAD,"cover","Cover Letter",true,"UPLOAD_COVER_LETTER",null,null,null,AtsPreparationPlanDtos.ItemStatus.NEEDS_ANSWER,true,null,null,null,null,0);
  when(plans.get(8L)).thenReturn(new AtsPreparationPlanDtos.Response(8L,null,null,List.of(item),null));
  var service=new PreparationNextBoundaryService(workflow,plans);
  assertThat(service.get(8L)).satisfies(b->{assertThat(b.owner()).isEqualTo("CAREEROS");assertThat(b.actionableUserWork()).isFalse();assertThat(b.compactStatus()).isEqualTo("Preparing cover letter");assertThat(b.batchPolicy()).isEqualTo("CONTINUE");});
  service.setJdbc(jdbc);
  when(jdbc.queryForMap(anyString(),eq(8L))).thenReturn(java.util.Map.of("status","SAVED"));
  when(jdbc.queryForObject(eq("select exists(select 1 from application_preparation_sessions where application_id=?)"),eq(Boolean.class),eq(8L))).thenReturn(true);
  when(jdbc.queryForObject(contains("writing_revisions"),eq(Boolean.class),eq(8L))).thenReturn(true);
  assertThat(service.project(8L)).satisfies(b->{assertThat(b.owner()).isEqualTo("USER");assertThat(b.actionableUserWork()).isTrue();assertThat(b.compactStatus()).isEqualTo("Needs You: Cover Letter");assertThat(b.batchPolicy()).isEqualTo("PAUSE");});
 }
 @Test void unavailableGenerationExposesWritingReviewWithoutInventingADraft(){
  var workflow=mock(ApplicationPreparationWorkflowService.class);var plans=mock(AtsPreparationPlanService.class);
  when(workflow.get(8L)).thenReturn(new PreparationWorkflowDtos.RunView(8L,"Employer","Engineer",PreparationWorkflowDtos.WorkflowState.WAITING_FOR_MATERIAL,1,0,0,0,1,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,List.of(),List.of(),List.of(),null));
  var item=new AtsPreparationPlanDtos.Item(AtsPreparationPlanDtos.ItemKind.UPLOAD,"cover","Cover Letter",true,"UPLOAD_COVER_LETTER",null,null,null,AtsPreparationPlanDtos.ItemStatus.NEEDS_ANSWER,true,null,null,null,null,0);
  when(plans.get(8L)).thenReturn(new AtsPreparationPlanDtos.Response(8L,null,null,List.of(item),null));
  var service=new PreparationNextBoundaryService(workflow,plans);
  var intelligence=mock(com.chengukargbo.careeros.intelligence.WritingIntelligenceService.class);service.intelligence(intelligence);
  assertThat(service.get(8L)).satisfies(b->{assertThat(b.kind()).isEqualTo("WRITING");assertThat(b.owner()).isEqualTo("USER");assertThat(b.actionableUserWork()).isTrue();assertThat(b.controllerType()).isEqualTo("LOCAL_WRITING");assertThat(b.safeReason()).contains("basic draft");});
  when(intelligence.available()).thenReturn(true);
  assertThat(service.get(8L).kind()).isEqualTo("WRITING_GENERATION");
  var jdbc=mock(JdbcTemplate.class);service.setJdbc(jdbc);
  when(jdbc.queryForMap(anyString(),eq(8L))).thenReturn(java.util.Map.of("status","SAVED"));
  when(jdbc.queryForObject(eq("select exists(select 1 from application_preparation_sessions where application_id=?)"),eq(Boolean.class),eq(8L))).thenReturn(true);
  when(jdbc.queryForObject(contains("Assisted generation is unavailable"),eq(Boolean.class),eq(8L),eq(8L))).thenReturn(true);
  assertThat(service.get(8L)).satisfies(b->{assertThat(b.kind()).isEqualTo("WRITING");assertThat(b.actionableUserWork()).isTrue();assertThat(b.safeReason()).contains("retry");});
 }
 @Test void anActiveClaimIsWorkingNotNoActionNeeded(){var workflow=mock(ApplicationPreparationWorkflowService.class);var jdbc=mock(JdbcTemplate.class);var service=new PreparationNextBoundaryService(workflow,mock(AtsPreparationPlanService.class));service.setJdbc(jdbc);when(jdbc.queryForMap(anyString(),eq(8L))).thenReturn(java.util.Map.of("status","SAVED"));when(jdbc.queryForObject(contains("state='RUNNING'"),eq(Boolean.class),eq(8L))).thenReturn(true);assertThat(service.project(8L).compactStatus()).isEqualTo("Preparing application");verify(workflow).adoptedLocalReview(8L);verifyNoMoreInteractions(workflow);}
}

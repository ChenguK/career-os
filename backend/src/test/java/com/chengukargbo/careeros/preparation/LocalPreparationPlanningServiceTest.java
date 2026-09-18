package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.generation.*;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.profile.*;
import com.chengukargbo.careeros.narratives.*;
import tools.jackson.databind.ObjectMapper;

class LocalPreparationPlanningServiceTest {
 private final ApplicationRepository applications=mock(ApplicationRepository.class);
 private final FormObservationSnapshotRepository snapshots=mock(FormObservationSnapshotRepository.class);
 private final ApplicationGenerationContextService contexts=mock(ApplicationGenerationContextService.class);
 private final GeneratedCoverLetterService letters=mock(GeneratedCoverLetterService.class);
 private final LocalPreparationPlanRepository plans=mock(LocalPreparationPlanRepository.class);
 private final ApplicationLockGuard locks=mock(ApplicationLockGuard.class);
 private final ObjectMapper json=new ObjectMapper();
 private final ApplicantProfileService profileVersions=mock(ApplicantProfileService.class);
 private final LocalPreparationPlanningService service=new LocalPreparationPlanningService(applications,snapshots,
  mock(PreparationAuthorityService.class),mock(ObservedQuestionMappingService.class),new ExactObservedOptionResolver(),
  contexts,letters,plans,locks,json,mock(ApplicantProfileRepository.class),mock(ApplicationNarrativeService.class),profileVersions);
 private final LocalPreparationPlanningService.Request request=new LocalPreparationPlanningService.Request(2L,"a".repeat(64),
  "Responsibilities\n- Build software","https://www.corporatetools.com/job-postings/software-engineer/",
  "https://www.corporatetools.com/jobs/why-work-here/","Please, don't use AI.");

 @Test void submittedApplicationCannotStartPlanning(){
  var app=mock(Application.class);when(applications.findById(1L)).thenReturn(Optional.of(app));when(app.getStatus()).thenReturn(ApplicationStatus.APPLIED);
  assertThatThrownBy(()->service.build(1L,request)).hasMessageContaining("Saved");
  verifyNoInteractions(contexts,letters,plans,snapshots);
 }
 @Test void staleSnapshotFailsBeforeContextOrMaterialWrites() throws Exception {
  fixture();var wrong=new LocalPreparationPlanningService.Request(99L,request.fingerprint(),request.ephemeralJobDescription(),request.jobSourceIdentity(),request.companySourceIdentity(),request.coverLetterInstruction());
  assertThatThrownBy(()->service.build(1L,wrong)).hasMessageContaining("lineage changed");verifyNoInteractions(contexts,letters,plans);
 }
 @Test void humanOnlyLetterAndCaptchaAreProjectedWithoutGeneration() throws Exception {
  fixture();var context=mock(ApplicationGenerationContext.class);when(context.resumeMaterialId()).thenReturn(7L);when(context.resumeDigest()).thenReturn("b".repeat(64));when(context.jobContextFingerprint()).thenReturn("c".repeat(64));
  when(contexts.build(1L,request.ephemeralJobDescription(),"Cover Letter")).thenReturn(context);
  when(contexts.currentExtraction(7L)).thenReturn(Optional.of(new com.chengukargbo.careeros.resume.ResumeExtractionService.View(9L,7L,"b".repeat(64),"1.1","CURRENT","{}",java.time.OffsetDateTime.parse("2026-01-01T00:00:00Z"))));
  when(contexts.contextResumeVersion(1L)).thenReturn("1");when(profileVersions.captureVerifiedVersion()).thenReturn(new ApplicantProfileService.VerifiedVersion(5L,1,"d".repeat(64)));
  when(plans.findByApplicationIdAndSnapshotIdAndFingerprint(anyLong(),anyLong(),anyString())).thenReturn(Optional.empty());
  when(plans.saveAndFlush(any())).thenAnswer(i->i.getArgument(0));
  var result=service.build(1L,request);
  assertThat(result.state()).isEqualTo("AWAITING_REQUIRED_USER_ANSWERS");
  assertThat(result.json()).contains("NEEDS_USER_AUTHORED_MATERIAL","HUMAN_ONLY","CAPTCHA","MANUAL","NOT_CREATED","NOT_AUTHORIZED","positional execution unsupported");
  assertThat(result.json()).doesNotContain(request.ephemeralJobDescription());verifyNoInteractions(letters);
  verify(plans).saveAndFlush(any(LocalPreparationPlan.class));
 }
 private void fixture() throws Exception {
  var app=mock(Application.class);when(applications.findById(1L)).thenReturn(Optional.of(app));when(app.getStatus()).thenReturn(ApplicationStatus.SAVED);when(locks.state(1L)).thenReturn(ApplicationLockState.NOT_SUBMITTED);
  var snapshot=mock(FormObservationSnapshot.class);var target=mock(ApplicationFormTarget.class);
  when(snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(1L)).thenReturn(Optional.of(snapshot));when(snapshot.getId()).thenReturn(2L);when(snapshot.getSnapshotFingerprint()).thenReturn(request.fingerprint());when(snapshot.getFormTarget()).thenReturn(target);
  when(target.getExternalFormKey()).thenReturn("exact-form");when(target.getNormalizedFormUrl()).thenReturn("https://www.corporatetools.com/jobs/application/");when(target.getExternalRequisitionId()).thenReturn("exact-requisition");
  var contract=new ObservationDtos.CustomObservationContract(CorporateToolsSchemaMappings.CONTRACT_VERSION,"exact-form",List.of(new ObservationDtos.ContractControl("file",ObservationDtos.Requiredness.REQUIRED,null,null,false,5242880L)),List.of(new ObservationDtos.RepeatedGroup("projects",List.of(),true)),true,"exact-submit",0);
  when(snapshot.getCustomContractJson()).thenReturn(json.writeValueAsString(contract));when(snapshot.getQuestions()).thenReturn(List.of());
  var material=mock(ObservedMaterialRequirement.class);when(material.getMaterialType()).thenReturn(PreparationEnums.MaterialType.COVER_LETTER);when(material.getExternalFieldId()).thenReturn("file");when(material.isRequired()).thenReturn(true);when(material.getAcceptTypes()).thenReturn("application/pdf,.pdf");when(snapshot.getMaterialRequirements()).thenReturn(List.of(material));
 }
}

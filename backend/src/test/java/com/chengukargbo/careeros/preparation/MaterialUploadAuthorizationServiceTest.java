package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import com.chengukargbo.careeros.answers.AnswerType;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.*;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;
import com.chengukargbo.careeros.preparation.ResumeUploadAuthorizationDtos.*;

@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness=Strictness.LENIENT)
class MaterialUploadAuthorizationServiceTest {
 @Mock ApplicationRepository applications;@Mock ApplicationPreparationSessionRepository sessions;
 @Mock FormObservationSnapshotRepository snapshots;@Mock ObservedMaterialRequirementRepository requirements;
 @Mock PreparationApprovalRepository approvals;@Mock PreparationApprovalRevocationRepository revocations;
 @Mock PreparationExecutionAuthorizationRepository executions;@Mock ApprovedFieldPlanRepository plans;
 @Mock ApprovedFieldPlanItemRepository planItems;@Mock FieldPreparationResultRepository results;
 @Mock CareerMaterialRepository materials;@Mock MaterialContentVerificationService verification;
 @Mock MaterialUploadAuthorizationRepository authorizations;@Mock ApplicationLockGuard locks;
 @Mock ApplicationAutomationService automation;@Mock MaterialUploadProviderPolicyRegistry providerPolicies;
 @Mock MaterialUploadResultRepository uploadResults;@Mock MaterialVerificationRecoveryAssessmentRepository recoveryAssessments;
 @InjectMocks MaterialUploadAuthorizationService service;
 Application app;ApplicationPreparationSession session;ApplicationFormTarget target;FormObservationSnapshot snapshot;
 PreparationApproval approval;PreparationApprovalItem upload;PreparationExecutionAuthorization execution;
 ApprovedFieldPlan plan;CareerMaterial material;ObservedMaterialRequirement requirement;
 static final OffsetDateTime VERSION=OffsetDateTime.parse("2026-08-19T01:59:35.533909Z");

 @BeforeEach void setup(){
  app=mock(Application.class);session=mock(ApplicationPreparationSession.class);target=mock(ApplicationFormTarget.class);
  snapshot=mock(FormObservationSnapshot.class);approval=mock(PreparationApproval.class);upload=mock(PreparationApprovalItem.class);
  execution=mock(PreparationExecutionAuthorization.class);plan=mock(ApprovedFieldPlan.class);material=mock(CareerMaterial.class);
  requirement=mock(ObservedMaterialRequirement.class);
  when(app.getId()).thenReturn(9L);when(app.getStatus()).thenReturn(ApplicationStatus.SAVED);when(app.getApplicationDate()).thenReturn(null);
  when(app.getResumeMaterial()).thenReturn(material);when(applications.findById(9L)).thenReturn(Optional.of(app));
  when(locks.state(9L)).thenReturn(ApplicationLockState.NOT_SUBMITTED);
  when(automation.get(9L)).thenReturn(new AutomationDtos.Response(1L,9L,State.APPROVED_FOR_PREP,SubmissionMode.PREPARE_ONLY,AtsType.ASHBY,0,0,0,null,null,null,null,OffsetDateTime.now()));
  when(session.getId()).thenReturn(33L);when(session.getApplication()).thenReturn(app);when(session.getState()).thenReturn(SessionState.READY_FOR_REVIEW);
  when(session.getFormTarget()).thenReturn(target);when(session.getCheckpointSnapshotHash()).thenReturn("a".repeat(64));
  when(sessions.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(9L)).thenReturn(Optional.of(session));
  when(sessions.findByIdAndApplicationId(33L,9L)).thenReturn(Optional.of(session));when(sessions.findForExecution(33L,9L)).thenReturn(Optional.of(session));
  when(target.getId()).thenReturn(1L);when(target.getNormalizedFormUrl()).thenReturn("https://jobs.ashbyhq.com/example/requisition");
  when(target.getExternalFormKey()).thenReturn("ashby:example:requisition");
  when(execution.getId()).thenReturn(27L);when(execution.getAuthorizedApprovalId()).thenReturn(28L);when(execution.getRequestedApprovalId()).thenReturn(28L);
  when(execution.isLegacyAuthorization()).thenReturn(true);
  when(execution.getApplicationId()).thenReturn(9L);when(execution.getSessionId()).thenReturn(33L);when(execution.getRequestedPlanHash()).thenReturn("b".repeat(64));
  when(executions.findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(33L,PreparationExecutionAuthorization.Result.AUTHORIZED)).thenReturn(Optional.of(execution));
  when(approval.getId()).thenReturn(28L);when(approval.getApplication()).thenReturn(app);when(approval.getSession()).thenReturn(session);
  when(approval.getSnapshot()).thenReturn(snapshot);when(approval.getSnapshotFingerprint()).thenReturn("a".repeat(64));
  when(approval.getPlanHash()).thenReturn("b".repeat(64));when(approval.getVersionNumber()).thenReturn(3);when(approval.getItems()).thenReturn(List.of(upload));
  when(approvals.findById(28L)).thenReturn(Optional.of(approval));when(approvals.findFirstByApplicationIdOrderByVersionNumberDescIdDesc(9L)).thenReturn(Optional.of(approval));
  when(snapshot.getId()).thenReturn(40L);when(snapshot.getPreparationSession()).thenReturn(session);when(snapshot.getFormTarget()).thenReturn(target);
  when(snapshot.getSnapshotFingerprint()).thenReturn("a".repeat(64));when(snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(9L)).thenReturn(Optional.of(snapshot));
  when(plan.getId()).thenReturn(15L);when(plan.getSession()).thenReturn(session);when(plans.findBySessionId(33L)).thenReturn(Optional.of(plan));
  List<ApprovedFieldPlanItem> approvedFields=List.of(field(),field(),field());
  when(planItems.findByPlanIdOrderByDisplayOrderAscIdAsc(15L)).thenReturn(approvedFields);
  List<FieldPreparationResult> preparedResults=List.of(prepared(),prepared(),prepared());
  when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(15L)).thenReturn(preparedResults);
  when(requirement.getMaterialType()).thenReturn(MaterialType.RESUME);when(requirement.getExternalFieldId()).thenReturn("_systemfield_resume");
  when(providerPolicies.authorize(any())).thenReturn(new MaterialUploadProviderPolicy.AuthorizationDescriptor(
    "ASHBY","SINGLE_FILE_UPLOAD","_systemfield_resume","FILE",1));
  when(requirements.findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(40L)).thenReturn(List.of(requirement));
  when(upload.getId()).thenReturn(81L);when(upload.getItemKind()).thenReturn("UPLOAD");when(upload.getExternalId()).thenReturn("_systemfield_resume");
  when(upload.getInputType()).thenReturn("UPLOAD_RESUME");when(upload.getMaterialType()).thenReturn("RESUME");when(upload.getReadinessState()).thenReturn("READY");
  when(upload.getMaterialId()).thenReturn(1L);when(upload.getMaterialStorageKey()).thenReturn("storage-key");when(upload.getMaterialFileSize()).thenReturn(41902L);when(upload.getMaterialUpdatedAt()).thenReturn(VERSION);
  when(upload.getMaterialSha256()).thenReturn("c".repeat(64));when(upload.getMaterialOriginalFilename()).thenReturn("resume.pdf");when(upload.getMaterialArtifactScope()).thenReturn("PROFILE");
  when(material.getId()).thenReturn(1L);when(material.getMaterialType()).thenReturn(CareerMaterial.MaterialType.RESUME);when(material.isActive()).thenReturn(true);
  when(material.getStorageKey()).thenReturn("storage-key");when(material.getFileSize()).thenReturn(41902L);when(material.getUpdatedAt()).thenReturn(VERSION);when(material.getContentSha256()).thenReturn("c".repeat(64));
  when(material.getOriginalFilename()).thenReturn("resume.pdf");when(material.getArtifactScope()).thenReturn("PROFILE");
  when(materials.findById(1L)).thenReturn(Optional.of(material));when(verification.verify(any())).thenReturn(new MaterialContentVerificationService.Result(MaterialContentVerificationService.Status.VERIFIED));
  when(authorizations.findBySession_IdOrderByIssuedAtDescIdDesc(33L)).thenReturn(List.of());
  when(authorizations.saveAndFlush(any())).thenAnswer(inv->{MaterialUploadAuthorization value=inv.getArgument(0);ReflectionTestUtils.setField(value,"id",52L);return value;});
 }

 @Test void reportsSafeSuccessfulEligibility(){Eligibility value=service.eligibility(9L);assertThat(value.eligible()).isTrue();
  assertThat(value.sessionId()).isEqualTo(33L);assertThat(value.snapshotId()).isEqualTo(40L);assertThat(value.preparationApprovalId()).isEqualTo(28L);
  assertThat(value.materialId()).isEqualTo(1L);assertThat(value.digestVerified()).isTrue();assertThat(value.provider()).isEqualTo("ASHBY");
  assertThat(value.externalId()).isEqualTo("_systemfield_resume");assertThat(value.expectedControlType()).isEqualTo("FILE");}

 @Test void createsOneImmutableUploadOnlyAuthorizationWithoutPrivateData(){AuthorizationResponse value=service.authorize(9L,request());
  assertThat(value.authorizationId()).isEqualTo(52L);assertThat(value.operation()).isEqualTo("SINGLE_FILE_UPLOAD");assertThat(value.status()).isEqualTo("CURRENT");
  assertThat(value.maximumUploadInteractions()).isEqualTo(1);assertThat(value.uploadAuthorized()).isTrue();assertThat(value.refillAuthorized()).isFalse();
  assertThat(value.contextualAnswerAuthorized()).isFalse();assertThat(value.submissionAuthorized()).isFalse();
  assertThat(value.toString()).doesNotContain("storage-key").doesNotContain("c".repeat(64)).doesNotContain("approved text");}

 @Test void authorizesMatchingApplicationUserMaterialWithoutGrantingSubmission(){applicationMaterial("APPLICATION_USER");
  AuthorizationResponse value=service.authorize(9L,request());
  assertThat(value.materialType()).isEqualTo("COVER_LETTER");assertThat(value.uploadAuthorized()).isTrue();
  assertThat(value.refillAuthorized()).isFalse();assertThat(value.contextualAnswerAuthorized()).isFalse();assertThat(value.submissionAuthorized()).isFalse();}

 @Test void authorizesMatchingApplicationGeneratedMaterial(){applicationMaterial("APPLICATION_GENERATED");when(upload.getMaterialGenerationVersion()).thenReturn(2);when(material.getGenerationVersion()).thenReturn(2);
  assertThat(service.authorize(9L,request()).materialType()).isEqualTo("COVER_LETTER");}

 @Test void executionResolvesFrozenApplicationUserMaterialWithoutResumeFallback(){applicationMaterial("APPLICATION_USER");
  MaterialUploadAuthorization authorization=currentAuthorization();when(app.getResumeMaterial()).thenReturn(null);
  assertThat(service.requireExecution(9L,33L,52L)).isSameAs(authorization);verify(materials,atLeastOnce()).findById(1L);}

 @Test void executionResolvesFrozenApplicationGeneratedMaterial(){applicationMaterial("APPLICATION_GENERATED");
  when(upload.getMaterialGenerationVersion()).thenReturn(2);when(material.getGenerationVersion()).thenReturn(2);
  MaterialUploadAuthorization authorization=currentAuthorization();when(app.getResumeMaterial()).thenReturn(null);
  assertThat(service.requireExecution(9L,33L,52L)).isSameAs(authorization);}

 @Test void executionPreservesSelectedResumeContract(){MaterialUploadAuthorization authorization=currentAuthorization();
  assertThat(service.requireExecution(9L,33L,52L)).isSameAs(authorization);}

 @Test void executionFailsClosedForAuthorizationApplicationAndMaterialScopeDrift(){applicationMaterial("APPLICATION_USER");
  MaterialUploadAuthorization authorization=currentAuthorization();Application other=mock(Application.class);when(other.getId()).thenReturn(10L);
  ReflectionTestUtils.setField(authorization,"application",other);
  assertThatThrownBy(()->service.requireExecution(9L,33L,52L)).hasMessageContaining("identity no longer matches");
  ReflectionTestUtils.setField(authorization,"application",app);when(material.getApplication()).thenReturn(other);
  assertThatThrownBy(()->service.requireExecution(9L,33L,52L)).hasMessageContaining("Frozen material identity");}

 @Test void executionFailsClosedForFrozenMaterialContentDrift(){applicationMaterial("APPLICATION_USER");currentAuthorization();
  when(material.getStorageKey()).thenReturn("new-key");when(upload.getMaterialStorageKey()).thenReturn("new-key");
  assertThatThrownBy(()->service.requireExecution(9L,33L,52L)).hasMessageContaining("identity no longer matches");
  when(material.getStorageKey()).thenReturn("storage-key");when(upload.getMaterialStorageKey()).thenReturn("storage-key");
  when(material.getOriginalFilename()).thenReturn("new.pdf");when(upload.getMaterialOriginalFilename()).thenReturn("new.pdf");
  assertThatThrownBy(()->service.requireExecution(9L,33L,52L)).hasMessageContaining("identity no longer matches");
  when(material.getOriginalFilename()).thenReturn("cover-letter.pdf");when(upload.getMaterialOriginalFilename()).thenReturn("cover-letter.pdf");
  when(material.getContentSha256()).thenReturn("d".repeat(64));when(upload.getMaterialSha256()).thenReturn("d".repeat(64));
  assertThatThrownBy(()->service.requireExecution(9L,33L,52L)).hasMessageContaining("identity no longer matches");}

 @Test void executionFailsClosedForProviderAndFormBindingDrift(){MaterialUploadAuthorization authorization=currentAuthorization();
  when(providerPolicies.authorize(any())).thenReturn(new MaterialUploadProviderPolicy.AuthorizationDescriptor("ASHBY","SINGLE_FILE_UPLOAD","other","FILE",1));
  assertThatThrownBy(()->service.requireExecution(9L,33L,52L)).hasMessageContaining("identity no longer matches");
  when(providerPolicies.authorize(any())).thenReturn(new MaterialUploadProviderPolicy.AuthorizationDescriptor("ASHBY","SINGLE_FILE_UPLOAD","_systemfield_resume","FILE",1));
  when(target.getNormalizedFormUrl()).thenReturn("https://jobs.ashbyhq.com/example/changed");
  assertThatThrownBy(()->service.requireExecution(9L,33L,52L)).hasMessageContaining("identity no longer matches");
  assertThat(authorization.getFormNormalizedUrl()).isNotEqualTo(target.getNormalizedFormUrl());}

 @Test void rejectsApplicationMaterialOwnedByAnotherApplication(){applicationMaterial("APPLICATION_USER");Application other=mock(Application.class);when(other.getId()).thenReturn(10L);when(material.getApplication()).thenReturn(other);assertCode("MATERIAL_IDENTITY_MISMATCH");}

 @Test void rejectsApplicationMaterialWithFrozenScopeDriftOrProfileScope(){applicationMaterial("APPLICATION_USER");when(upload.getMaterialArtifactScope()).thenReturn("APPLICATION_GENERATED");assertCode("MATERIAL_IDENTITY_MISMATCH");
  when(upload.getMaterialArtifactScope()).thenReturn("PROFILE");when(material.getArtifactScope()).thenReturn("PROFILE");when(material.isApplicationScoped()).thenReturn(false);assertCode("MATERIAL_IDENTITY_MISMATCH");}

 @Test void rejectsApplicationMaterialFrozenIdentityAndContentDrift(){applicationMaterial("APPLICATION_USER");when(upload.getMaterialId()).thenReturn(2L);assertCode("APPROVED_MATERIAL_MISSING");
  when(upload.getMaterialId()).thenReturn(1L);when(upload.getMaterialOriginalFilename()).thenReturn("other.pdf");assertCode("MATERIAL_IDENTITY_MISMATCH");
  when(upload.getMaterialOriginalFilename()).thenReturn("cover-letter.pdf");when(upload.getMaterialFileSize()).thenReturn(41903L);assertCode("MATERIAL_IDENTITY_MISMATCH");
  when(upload.getMaterialFileSize()).thenReturn(41902L);when(upload.getMaterialSha256()).thenReturn("d".repeat(64));assertCode("MATERIAL_IDENTITY_MISMATCH");}

 @Test void rejectsApplicationMaterialProviderFieldAndFrozenPlanMismatch(){applicationMaterial("APPLICATION_USER");when(upload.getExternalId()).thenReturn("other");assertCode("UPLOAD_CONTRACT_MISMATCH");
  when(upload.getExternalId()).thenReturn("cover_letter");when(approval.getItems()).thenReturn(List.of());assertCode("APPROVED_MATERIAL_MISSING");}

 @Test void duplicateActiveRequestIsIdempotent(){AuthorizationResponse first=service.authorize(9L,request());
  ArgumentCaptor<MaterialUploadAuthorization> capture=ArgumentCaptor.forClass(MaterialUploadAuthorization.class);verify(authorizations).saveAndFlush(capture.capture());
  when(authorizations.findBySession_IdOrderByIssuedAtDescIdDesc(33L)).thenReturn(List.of(capture.getValue()));
  AuthorizationResponse second=service.authorize(9L,request());assertThat(second.authorizationId()).isEqualTo(first.authorizationId());verify(authorizations,times(1)).saveAndFlush(any());}

 @Test void failsClosedForMaterialAndStorageIntegrityProblems(){when(material.getContentSha256()).thenReturn(null);assertCode("MATERIAL_DIGEST_MISSING");
  when(material.getContentSha256()).thenReturn("bad");assertCode("MATERIAL_DIGEST_MISSING");
  when(material.getContentSha256()).thenReturn("c".repeat(64));when(verification.verify(any())).thenReturn(new MaterialContentVerificationService.Result(MaterialContentVerificationService.Status.DIGEST_MISMATCH));assertCode("MATERIAL_VERIFICATION_DIGEST_MISMATCH");
  when(verification.verify(any())).thenReturn(new MaterialContentVerificationService.Result(MaterialContentVerificationService.Status.STORAGE_MISSING));assertCode("MATERIAL_VERIFICATION_STORAGE_MISSING");
  when(verification.verify(any())).thenReturn(new MaterialContentVerificationService.Result(MaterialContentVerificationService.Status.SIZE_MISMATCH));assertCode("MATERIAL_VERIFICATION_SIZE_MISMATCH");
  when(verification.verify(any())).thenReturn(new MaterialContentVerificationService.Result(MaterialContentVerificationService.Status.VERIFIED));when(material.isActive()).thenReturn(false);assertCode("MATERIAL_IDENTITY_MISMATCH");}

 @Test void failsClosedForMaterialTypeVersionAndSelectionDrift(){when(material.getMaterialType()).thenReturn(null);assertCode("MATERIAL_IDENTITY_MISMATCH");
  when(material.getMaterialType()).thenReturn(CareerMaterial.MaterialType.RESUME);when(material.getUpdatedAt()).thenReturn(VERSION.plusSeconds(1));assertCode("MATERIAL_IDENTITY_MISMATCH");
  when(material.getUpdatedAt()).thenReturn(VERSION);when(app.getResumeMaterial()).thenReturn(null);assertCode("MATERIAL_IDENTITY_MISMATCH");}

 @Test void failsClosedForLineagePreparationAndProviderDrift(){when(session.getState()).thenReturn(SessionState.WAITING_FOR_USER);assertCode("SESSION_NOT_READY_FOR_REVIEW");
  when(session.getState()).thenReturn(SessionState.READY_FOR_REVIEW);when(snapshot.getSnapshotFingerprint()).thenReturn("d".repeat(64));assertCode("SNAPSHOT_LINEAGE_MISMATCH");
  when(snapshot.getSnapshotFingerprint()).thenReturn("a".repeat(64));when(execution.getRequestedPlanHash()).thenReturn("d".repeat(64));assertCode("APPROVAL_LINEAGE_MISMATCH");
  when(execution.getRequestedPlanHash()).thenReturn("b".repeat(64));FieldPreparationResult onePrepared=prepared();when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(15L)).thenReturn(List.of(onePrepared));assertCode("FIELD_PREPARATION_INCOMPLETE");
  List<FieldPreparationResult> allPrepared=List.of(prepared(),prepared(),prepared());when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(15L)).thenReturn(allPrepared);when(requirement.getExternalFieldId()).thenReturn("other");assertCode("UPLOAD_CONTRACT_MISMATCH");
  when(requirement.getExternalFieldId()).thenReturn("_systemfield_resume");when(upload.getInputType()).thenReturn("UPLOAD_OTHER");assertCode("UPLOAD_CONTRACT_MISMATCH");
  when(upload.getInputType()).thenReturn("UPLOAD_RESUME");when(providerPolicies.authorize(any())).thenThrow(new com.chengukargbo.careeros.common.exception.BusinessValidationException("unsupported"));assertCode("PROVIDER_CAPABILITY_UNSUPPORTED");}

 @Test void failsClosedForSnapshotApprovalPlanAndUploadIdentityDrift(){FormObservationSnapshot otherSnapshot=mock(FormObservationSnapshot.class);when(otherSnapshot.getId()).thenReturn(41L);when(snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(9L)).thenReturn(Optional.of(otherSnapshot));assertCode("SNAPSHOT_LINEAGE_MISMATCH");
  when(snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(9L)).thenReturn(Optional.of(snapshot));when(approval.getSnapshotFingerprint()).thenReturn("d".repeat(64));assertCode("SNAPSHOT_LINEAGE_MISMATCH");
  when(approval.getSnapshotFingerprint()).thenReturn("a".repeat(64));ApplicationPreparationSession otherSession=mock(ApplicationPreparationSession.class);when(otherSession.getId()).thenReturn(34L);when(approval.getSession()).thenReturn(otherSession);assertCode("APPROVAL_LINEAGE_MISMATCH");
  when(approval.getSession()).thenReturn(session);when(approval.getPlanHash()).thenReturn("d".repeat(64));assertCode("APPROVAL_LINEAGE_MISMATCH");
  when(approval.getPlanHash()).thenReturn("b".repeat(64));when(requirements.findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(40L)).thenReturn(List.of());assertCode("UPLOAD_IDENTITY_MISSING");
  when(requirements.findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(40L)).thenReturn(List.of(requirement));when(upload.getExternalId()).thenReturn("other");assertCode("UPLOAD_CONTRACT_MISMATCH");}

 @Test void failsClosedForApplicationLockModeAndRequestIdentity(){when(app.getStatus()).thenReturn(ApplicationStatus.APPLIED);assertCode("APPLICATION_NOT_SAVED");
  when(app.getStatus()).thenReturn(ApplicationStatus.SAVED);when(locks.state(9L)).thenReturn(ApplicationLockState.SUBMITTED);assertCode("APPLICATION_LOCKED");
  when(locks.state(9L)).thenReturn(ApplicationLockState.NOT_SUBMITTED);when(automation.get(9L)).thenReturn(new AutomationDtos.Response(1L,9L,State.APPROVED_FOR_PREP,SubmissionMode.REQUIRE_REVIEW_BEFORE_SUBMIT,AtsType.ASHBY,0,0,0,null,null,null,null,OffsetDateTime.now()));assertCode("AUTOMATION_PERMISSION");
  setupAutomation();assertThatThrownBy(()->service.authorize(9L,new AuthorizeRequest(33L,40L,28L,27L,15L,2L,"b".repeat(64),true))).hasMessageContaining("Requested resume-upload continuation identity");}

 @Test void rejectsExpiredConsumedAndRevokedAuthorization(){MaterialUploadAuthorization value=service.authorize(9L,request())==null?null:capture();
  when(authorizations.findById(52L)).thenReturn(Optional.of(value));ReflectionTestUtils.setField(value,"expiresAt",OffsetDateTime.now().minusMinutes(1));assertThatThrownBy(()->service.requireCurrent(52L)).hasMessageContaining("expired");
  ReflectionTestUtils.setField(value,"expiresAt",OffsetDateTime.now().plusMinutes(1));ReflectionTestUtils.setField(value,"consumedAt",OffsetDateTime.now());assertThatThrownBy(()->service.requireCurrent(52L)).hasMessageContaining("consumed");
  ReflectionTestUtils.setField(value,"consumedAt",null);ReflectionTestUtils.setField(value,"revokedAt",OffsetDateTime.now());assertThatThrownBy(()->service.requireCurrent(52L)).hasMessageContaining("revoked");}

 @Test void consumesExactlyOnceUnderRepositoryLock(){service.authorize(9L,request());MaterialUploadAuthorization value=capture();
  clearInvocations(authorizations);when(authorizations.findForUpdate(52L)).thenReturn(Optional.of(value));service.consume(52L);
  assertThat(value.getConsumedAt()).isNotNull();verify(authorizations).saveAndFlush(value);
  assertThatThrownBy(()->service.consume(52L)).hasMessageContaining("consumed");}

 private void assertCode(String code){assertThat(service.eligibility(9L).reasonCode()).isEqualTo(code);}
 private void setupAutomation(){when(automation.get(9L)).thenReturn(new AutomationDtos.Response(1L,9L,State.APPROVED_FOR_PREP,SubmissionMode.PREPARE_ONLY,AtsType.ASHBY,0,0,0,null,null,null,null,OffsetDateTime.now()));}
 private void applicationMaterial(String scope){
  when(material.getMaterialType()).thenReturn(CareerMaterial.MaterialType.COVER_LETTER);when(material.getApplication()).thenReturn(app);
  when(material.getArtifactScope()).thenReturn(scope);when(material.isApplicationScoped()).thenReturn(true);when(material.getOriginalFilename()).thenReturn("cover-letter.pdf");
  when(requirement.getMaterialType()).thenReturn(MaterialType.COVER_LETTER);when(requirement.getExternalFieldId()).thenReturn("cover_letter");
  when(upload.getExternalId()).thenReturn("cover_letter");when(upload.getInputType()).thenReturn("UPLOAD_COVER_LETTER");when(upload.getMaterialType()).thenReturn("COVER_LETTER");
  when(upload.getMaterialOriginalFilename()).thenReturn("cover-letter.pdf");when(upload.getMaterialArtifactScope()).thenReturn(scope);
  when(providerPolicies.authorize(any())).thenReturn(new MaterialUploadProviderPolicy.AuthorizationDescriptor("GENERIC","SINGLE_FILE_UPLOAD","cover_letter","FILE",1));
 }
 private AuthorizeRequest request(){return new AuthorizeRequest(33L,40L,28L,27L,15L,1L,"b".repeat(64),true);}
 private MaterialUploadAuthorization currentAuthorization(){service.authorize(9L,request());MaterialUploadAuthorization value=capture();
  when(authorizations.findById(52L)).thenReturn(Optional.of(value));return value;}
 private MaterialUploadAuthorization capture(){ArgumentCaptor<MaterialUploadAuthorization> capture=ArgumentCaptor.forClass(MaterialUploadAuthorization.class);verify(authorizations,atLeastOnce()).saveAndFlush(capture.capture());return capture.getValue();}
 private ApprovedFieldPlanItem field(){ApprovedFieldPlanItem f=mock(ApprovedFieldPlanItem.class);when(f.getValueSource()).thenReturn(ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL);when(f.getSourceRecordId()).thenReturn(28L);when(f.getAnswerType()).thenReturn(AnswerType.TEXT);when(f.getExternalId()).thenReturn(UUID.randomUUID().toString());when(f.getTextValue()).thenReturn("approved text");return f;}
 private FieldPreparationResult prepared(){FieldPreparationResult r=mock(FieldPreparationResult.class);when(r.getOutcome()).thenReturn(FieldPreparationResult.Outcome.PREPARED);return r;}
}

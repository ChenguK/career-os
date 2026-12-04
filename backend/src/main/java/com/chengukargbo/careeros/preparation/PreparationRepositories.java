package com.chengukargbo.careeros.preparation;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

interface ApplicationFormTargetRepository extends JpaRepository<ApplicationFormTarget, Long> {
    Optional<ApplicationFormTarget> findByApplicationId(Long applicationId);
}

interface ApplicationPreparationSessionRepository
        extends JpaRepository<ApplicationPreparationSession, Long> {
    Optional<ApplicationPreparationSession> findFirstByApplicationIdOrderByCreatedAtDescIdDesc(
            Long applicationId);

    List<ApplicationPreparationSession> findByApplicationIdOrderByCreatedAtDescIdDesc(
            Long applicationId);

    Optional<ApplicationPreparationSession> findByIdAndApplicationId(Long id, Long applicationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            "select s from ApplicationPreparationSession s where s.id=:id and s.application.id=:applicationId")
    Optional<ApplicationPreparationSession> findForExecution(
            @Param("id") Long id, @Param("applicationId") Long applicationId);
}

interface PreparationSessionEventRepository extends JpaRepository<PreparationSessionEvent, Long> {
    List<PreparationSessionEvent> findBySessionApplicationIdOrderByOccurredAtAscIdAsc(
            Long applicationId);
}

interface FormObservationSnapshotRepository extends JpaRepository<FormObservationSnapshot, Long> {
    Optional<FormObservationSnapshot> findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(
            Long applicationId);

    List<FormObservationSnapshot> findByFormTargetApplicationIdOrderBySequenceNumberDesc(
            Long applicationId);

    Optional<FormObservationSnapshot> findByIdAndFormTargetApplicationId(
            Long id, Long applicationId);
}

interface ObservedQuestionRepository extends JpaRepository<ObservedQuestion, Long> {
    List<ObservedQuestion> findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(
            Long snapshotId);
}

interface ObservedMaterialRequirementRepository
        extends JpaRepository<ObservedMaterialRequirement, Long> {
    List<ObservedMaterialRequirement> findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(
            Long snapshotId);
}

interface ApprovedFieldPlanRepository extends JpaRepository<ApprovedFieldPlan, Long> {
    Optional<ApprovedFieldPlan> findBySessionId(Long sessionId);
}

interface ApprovedFieldPlanItemRepository extends JpaRepository<ApprovedFieldPlanItem, Long> {
    List<ApprovedFieldPlanItem> findByPlanIdOrderByDisplayOrderAscIdAsc(Long planId);
}

interface FieldPreparationResultRepository extends JpaRepository<FieldPreparationResult, Long> {
    List<FieldPreparationResult> findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(
            Long planId);

    boolean existsByPlanItemId(Long planItemId);
}

interface PreparationReviewRepository extends JpaRepository<PreparationReview, Long> {
    Optional<PreparationReview> findBySessionId(Long sessionId);
}

interface PreparationManualReviewCompletionRepository
        extends JpaRepository<PreparationManualReviewCompletion, Long> {
    Optional<PreparationManualReviewCompletion> findBySessionId(Long sessionId);
}

interface ApprovedMaterialPlanRepository extends JpaRepository<ApprovedMaterialPlan, Long> {
    Optional<ApprovedMaterialPlan> findBySessionId(Long sessionId);
}

interface ObservedQuestionMappingRepository extends JpaRepository<ObservedQuestionMapping, Long> {
    Optional<ObservedQuestionMapping> findByFormTargetApplicationIdAndExternalQuestionId(
            Long applicationId, String externalQuestionId);

    List<ObservedQuestionMapping> findByFormTargetApplicationIdOrderByExternalQuestionIdAsc(
            Long applicationId);

    Optional<ObservedQuestionMapping> findByIdAndFormTargetApplicationId(
            Long id, Long applicationId);
}

interface ObservedQuestionMappingHistoryRepository
        extends JpaRepository<ObservedQuestionMappingHistory, Long> {
    List<ObservedQuestionMappingHistory> findByMappingIdOrderByOccurredAtAscIdAsc(Long mappingId);
}

interface PreparationApprovalRepository extends JpaRepository<PreparationApproval, Long> {
    Optional<PreparationApproval> findFirstByApplicationIdOrderByVersionNumberDescIdDesc(
            Long applicationId);

    long countByApplicationId(Long applicationId);
}

interface PreparationApprovalRevocationRepository
        extends JpaRepository<PreparationApprovalRevocation, Long> {
    Optional<PreparationApprovalRevocation> findByApprovalId(Long approvalId);

    boolean existsByApprovalId(Long approvalId);
}

interface PreparationExecutionAuthorizationRepository
        extends JpaRepository<PreparationExecutionAuthorization, Long> {
    Optional<PreparationExecutionAuthorization>
            findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(
                    Long sessionId, PreparationExecutionAuthorization.Result result);

    List<PreparationExecutionAuthorization> findByApplicationIdOrderByOccurredAtDescIdDesc(
            Long applicationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from PreparationExecutionAuthorization a where a.id=:id")
    Optional<PreparationExecutionAuthorization> findForAttempt(@Param("id") Long id);
}

interface PreparationExecutionAttemptRepository
        extends JpaRepository<PreparationExecutionAttempt, Long> {
    Optional<PreparationExecutionAttempt> findByExecutionAuthorizationId(Long authorizationId);

    List<PreparationExecutionAttempt> findBySessionIdOrderByStartedAtDescIdDesc(Long sessionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from PreparationExecutionAttempt a where a.id=:id")
    Optional<PreparationExecutionAttempt> findForUpdate(@Param("id") Long id);
}

interface PreparationExecutionAttemptEventRepository
        extends JpaRepository<PreparationExecutionAttemptEvent, Long> {
    List<PreparationExecutionAttemptEvent> findByAttemptIdOrderByOccurredAtAscIdAsc(Long attemptId);

    Optional<PreparationExecutionAttemptEvent> findByAttemptIdAndEventType(
            Long attemptId, PreparationExecutionAttemptEvent.Type type);
}

interface LegacyPreparationExecutionReconciliationRepository
        extends JpaRepository<LegacyPreparationExecutionReconciliation, Long> {
    Optional<LegacyPreparationExecutionReconciliation> findByExecutionAuthorizationId(
            Long authorizationId);
}

interface TextRestorationAuthorizationRepository
        extends JpaRepository<TextRestorationAuthorization, Long> {
    List<TextRestorationAuthorization> findByApplicationIdOrderByIssuedAtDescIdDesc(
            Long applicationId);

    List<TextRestorationAuthorization> findBySession_IdOrderByIssuedAtDescIdDesc(Long sessionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from TextRestorationAuthorization a where a.id=:id")
    Optional<TextRestorationAuthorization> findForUpdate(@Param("id") Long id);

    boolean existsBySession_Id(Long sessionId);
}

interface HumanApplicationAnswerCaptureRepository
        extends JpaRepository<HumanApplicationAnswerCapture, Long> {
    Optional<HumanApplicationAnswerCapture> findFirstByApplicationIdOrderByIdDesc(
            Long applicationId);

    Optional<HumanApplicationAnswerCapture> findBySupervisedBrowserSessionId(
            Long supervisedBrowserSessionId);
}

interface MaterialUploadAuthorizationRepository
        extends JpaRepository<MaterialUploadAuthorization, Long> {
    List<MaterialUploadAuthorization> findByApplicationIdOrderByIssuedAtDescIdDesc(
            Long applicationId);

    List<MaterialUploadAuthorization> findBySession_IdOrderByIssuedAtDescIdDesc(Long sessionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from MaterialUploadAuthorization a where a.id=:id")
    Optional<MaterialUploadAuthorization> findForUpdate(@Param("id") Long id);
}

interface MaterialUploadByteCapabilityRepository
        extends JpaRepository<MaterialUploadByteCapability, Long> {
    Optional<MaterialUploadByteCapability> findByAuthorizationId(Long authorizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from MaterialUploadByteCapability c where c.tokenHash=:tokenHash")
    Optional<MaterialUploadByteCapability> findForFetch(@Param("tokenHash") String tokenHash);
}

interface MaterialUploadResultRepository extends JpaRepository<MaterialUploadResult, Long> {
    Optional<MaterialUploadResult> findByAuthorizationId(Long authorizationId);

    List<MaterialUploadResult> findByApplicationIdOrderByOccurredAtDescIdDesc(Long applicationId);
}

interface MaterialUploadProviderVerificationRepository
        extends JpaRepository<MaterialUploadProviderVerification, Long> {
    Optional<MaterialUploadProviderVerification> findByUploadResultId(Long resultId);

    Optional<MaterialUploadProviderVerification> findByVerificationKey(String verificationKey);
}

interface MaterialVerificationRecoveryAssessmentRepository
        extends JpaRepository<MaterialVerificationRecoveryAssessment, Long> {
    Optional<MaterialVerificationRecoveryAssessment> findByVerification_Id(Long verificationId);

    Optional<MaterialVerificationRecoveryAssessment> findByUploadResult_Id(Long resultId);
}

interface MaterialUploadRetentionVerificationRepository
        extends JpaRepository<MaterialUploadRetentionVerification, Long> {
    Optional<MaterialUploadRetentionVerification> findByVerificationKey(String verificationKey);

    Optional<MaterialUploadRetentionVerification>
            findFirstByUploadResultIdOrderByObservedAtDescIdDesc(Long resultId);

    List<MaterialUploadRetentionVerification> findByUploadResultIdOrderByObservedAtAscIdAsc(
            Long resultId);
}

interface MaterialUploadTriggerDiagnosticRepository
        extends JpaRepository<MaterialUploadTriggerDiagnostic, Long> {
    Optional<MaterialUploadTriggerDiagnostic> findByUploadResultId(Long resultId);

    Optional<MaterialUploadTriggerDiagnostic> findByDiagnosticKey(String diagnosticKey);
}

interface TextRestorationResultRepository extends JpaRepository<TextRestorationResult, Long> {
    List<TextRestorationResult> findByAuthorizationIdOrderByIdAsc(Long authorizationId);

    boolean existsByAuthorizationId(Long authorizationId);
}

interface TextRestorationProgressEventRepository
        extends JpaRepository<TextRestorationProgressEvent, Long> {
    List<TextRestorationProgressEvent> findByAuthorizationIdOrderByIdAsc(Long authorizationId);
}

interface SubmissionAuthorizationRepository extends JpaRepository<SubmissionAuthorization, Long> {
    List<SubmissionAuthorization> findByApplication_IdOrderByIssuedAtDescIdDesc(Long applicationId);

    List<SubmissionAuthorization> findBySession_IdOrderByIssuedAtDescIdDesc(Long sessionId);

    boolean existsBySession_Id(Long sessionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from SubmissionAuthorization a where a.id=:id")
    Optional<SubmissionAuthorization> findForUpdate(@Param("id") Long id);
}

interface SubmissionAttemptResultRepository extends JpaRepository<SubmissionAttemptResult, Long> {
    Optional<SubmissionAttemptResult> findByAuthorization_Id(Long authorizationId);

    List<SubmissionAttemptResult> findByApplicationIdOrderByOccurredAtDescIdDesc(
            Long applicationId);

    boolean existsByApplicationIdAndStatus(
            Long applicationId, SubmissionAttemptResult.Status status);
}

interface SubmissionProviderVerificationRepository
        extends JpaRepository<SubmissionProviderVerification, Long> {
    Optional<SubmissionProviderVerification> findByResult_Id(Long resultId);

    Optional<SubmissionProviderVerification> findByVerificationKey(String verificationKey);
}

interface PreparationHumanResponseRepository extends JpaRepository<PreparationHumanResponse, Long> {
    List<PreparationHumanResponse> findByApplicationIdOrderByCreatedAtAscIdAsc(Long applicationId);

    List<PreparationHumanResponse>
            findByApplicationIdAndSessionIdAndSnapshotIdOrderByCreatedAtAscIdAsc(
                    Long applicationId, Long sessionId, Long snapshotId);
}

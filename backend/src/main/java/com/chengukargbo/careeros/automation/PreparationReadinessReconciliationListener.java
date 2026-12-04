package com.chengukargbo.careeros.automation;

import com.chengukargbo.careeros.applications.ApplicationRepository;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class PreparationReadinessReconciliationListener {
    private final ApplicationAutomationService automation;
    private final ApplicationRepository applications;

    public PreparationReadinessReconciliationListener(
            ApplicationAutomationService automation, ApplicationRepository applications) {
        this.automation = automation;
        this.applications = applications;
    }

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService continuation;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public void continueAuthorizedWork(PreparationReadinessChanged event) {
        if (event.applicationId() == null || continuation == null) {
            return;
        }
        try {
            continuation.resumeForApplication(event.applicationId(), java.util.List.of());
        } catch (RuntimeException failure) {
            // The applicant's change is already durable. Existing progress/recovery remains
            // authoritative.
            org.slf4j.LoggerFactory.getLogger(getClass())
                    .warn(
                            "Saved preparation could not automatically continue for application {}",
                            event.applicationId());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void reconcile(PreparationReadinessChanged event) {
        try {
            if (event.applicationId() != null) {
                automation.recalculate(event.applicationId());
                return;
            }
            applications.findAllIds().forEach(automation::recalculate);
        } catch (RuntimeException primary) {
            // Rethrow, never catch-and-continue in a rollback-only snapshot transaction.
            throw com.chengukargbo.careeros.preparation.SnapshotPersistenceFailure.readiness(
                    primary);
        }
    }
}

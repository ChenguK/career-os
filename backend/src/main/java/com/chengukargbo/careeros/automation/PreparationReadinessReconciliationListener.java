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

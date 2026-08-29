package com.chengukargbo.careeros.automation;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import com.chengukargbo.careeros.applications.ApplicationRepository;

@Component
public class PreparationReadinessReconciliationListener {
    private final ApplicationAutomationService automation;
    private final ApplicationRepository applications;

    public PreparationReadinessReconciliationListener(
        ApplicationAutomationService automation,
        ApplicationRepository applications
    ) {
        this.automation = automation;
        this.applications = applications;
    }

    @TransactionalEventListener(
        phase = TransactionPhase.BEFORE_COMMIT,
        fallbackExecution = true
    )
    public void reconcile(PreparationReadinessChanged event) {
        if (event.applicationId() != null) {
            automation.recalculate(event.applicationId());
            return;
        }
        applications.findAllIds().forEach(automation::recalculate);
    }
}

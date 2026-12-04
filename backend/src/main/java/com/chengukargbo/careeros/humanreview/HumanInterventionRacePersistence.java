package com.chengukargbo.careeros.humanreview;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class HumanInterventionRacePersistence {
    private final HumanReviewTaskRepository tasks;
    private final HumanInterventionRecoveryOperationRepository operations;

    HumanInterventionRacePersistence(
            HumanReviewTaskRepository tasks,
            HumanInterventionRecoveryOperationRepository operations) {
        this.tasks = tasks;
        this.operations = operations;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    HumanReviewTask insert(HumanReviewTask value) {
        return tasks.saveAndFlush(value);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    HumanInterventionRecoveryOperation insert(HumanInterventionRecoveryOperation value) {
        return operations.saveAndFlush(value);
    }
}

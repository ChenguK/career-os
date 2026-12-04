package com.chengukargbo.careeros.applications;

import com.chengukargbo.careeros.applications.history.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

/** Records independently reviewed receipt, without mutating execution grants or historical sessions. */
@Service
@Transactional
public class HistoricalSubmissionReconciliationService {
    private final ApplicationRepository applications;
    private final ApplicationStatusHistoryService history;
    private final ApplicationLockService locks;

    public HistoricalSubmissionReconciliationService(
            ApplicationRepository applications,
            ApplicationStatusHistoryService history,
            ApplicationLockService locks) {
        this.applications = applications;
        this.history = history;
        this.locks = locks;
    }

    public void record(Long app, LocalDate submissionDate, UUID decision) {
        if (submissionDate == null || submissionDate.isAfter(LocalDate.now())) {
            throw new BusinessValidationException(
                    "An independently verified submission date is required.");
        }
        var application = applications.lockForMaterialSelectionById(app).orElseThrow();
        var previous = application.getStatus();
        if (previous != ApplicationStatus.SAVED && previous != ApplicationStatus.PREPARING) {
            return;
        } // Preserve later lifecycle states.
        locks.initialize(application);
        locks.requireManualSubmission(app);
        application.recordManualSubmission(submissionDate);
        applications.saveAndFlush(application);
        history.recordTransition(application, previous, ApplicationTransitionSource.SYSTEM);
        locks.recordHistoricalSubmission(app, decision);
    }
}

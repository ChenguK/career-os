package com.chengukargbo.careeros.applications;

import com.chengukargbo.careeros.applications.ManualSubmissionDtos.Response;
import com.chengukargbo.careeros.applications.dto.ApplicationResponse;
import com.chengukargbo.careeros.applications.history.ApplicationStatusHistoryService;
import com.chengukargbo.careeros.applications.history.ApplicationTransitionSource;
import com.chengukargbo.careeros.applications.lock.ApplicationLockService;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.GeneratedCoverLetterService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

@Service
@Transactional
public class ManualSubmissionService {
    private final ApplicationRepository applications;
    private final ApplicationStatusHistoryService statusHistory;
    private final ApplicationLockService locks;
    private GeneratedCoverLetterService coverLetters;
    private ManualSubmissionCleanupService cleanup;

    public ManualSubmissionService(
            ApplicationRepository applications,
            ApplicationStatusHistoryService statusHistory,
            ApplicationLockService locks) {
        this.applications = applications;
        this.statusHistory = statusHistory;
        this.locks = locks;
    }

    @Autowired(required = false)
    void setCoverLetters(GeneratedCoverLetterService value) {
        coverLetters = value;
    }

    @Autowired(required = false)
    void setCleanup(ManualSubmissionCleanupService value) {
        cleanup = value;
    }

    public Response markApplied(Long app, LocalDate date, String notes) {
        if (notes != null && notes.length() > 4000) {
            throw new BusinessValidationException(
                    "Confirmation notes must be 4000 characters or fewer");
        }
        var result = markApplied(app, date);
        if (notes != null && !notes.isBlank()) {
            var application =
                    applications
                            .findById(app)
                            .orElseThrow(() -> new ApplicationNotFoundException(app));
            application.appendManualSubmissionNotes(notes.trim());
            result =
                    new Response(
                            ApplicationResponse.from(applications.saveAndFlush(application)),
                            result.lock());
        }
        return result;
    }

    public Response markApplied(Long applicationId, LocalDate applicationDate) {
        if (applicationDate == null) {
            throw new BusinessValidationException("Application date is required");
        }
        if (applicationDate.isAfter(LocalDate.now())) {
            throw new BusinessValidationException("Application date cannot be in the future");
        }

        Application application =
                applications
                        .findById(applicationId)
                        .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
        ApplicationStatus previous = application.getStatus();
        if (previous == ApplicationStatus.APPLIED
                && applicationDate.equals(application.getApplicationDate())) {
            var existing = locks.get(applicationId);
            if (existing.lockState()
                    != com.chengukargbo.careeros.applications.lock.ApplicationLockState.SUBMITTED) {
                throw new BusinessValidationException(
                        "Applied application has inconsistent submission lock");
            }
            if (cleanup != null) {
                cleanup.cleanup(applicationId);
            }
            return new Response(ApplicationResponse.from(application), existing);
        }
        if (previous != ApplicationStatus.SAVED && previous != ApplicationStatus.PREPARING) {
            throw new BusinessValidationException(
                    "Only Saved or Preparing applications can be marked as Applied");
        }

        locks.requireManualSubmission(applicationId);
        application.recordManualSubmission(applicationDate);
        Application saved = applications.saveAndFlush(application);
        statusHistory.recordTransition(saved, previous, ApplicationTransitionSource.USER);
        var lock = locks.recordManualSubmission(applicationId);
        if (cleanup != null) {
            cleanup.cleanup(applicationId);
        }
        if (coverLetters != null) {
            coverLetters.cleanup(applicationId, "MANUAL_SUBMISSION_CONFIRMED");
        }
        return new Response(ApplicationResponse.from(saved), lock);
    }
}

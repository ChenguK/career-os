package com.chengukargbo.careeros.applications;

import com.chengukargbo.careeros.batch.ApplicationBatchService;
import com.chengukargbo.careeros.humanreview.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.*;

@Service
public class ManualSubmissionCleanupService {
    private final JdbcTemplate jdbc;
    private final OwnedSupervisedWorkerRegistry workers;
    private final HumanReviewService humans;
    private final ApplicationBatchService batches;

    public ManualSubmissionCleanupService(
            JdbcTemplate j,
            OwnedSupervisedWorkerRegistry w,
            HumanReviewService h,
            ApplicationBatchService b) {
        jdbc = j;
        workers = w;
        humans = h;
        batches = b;
    }

    public void cleanup(Long id) {
        for (String table :
                new String[] {
                    "text_restoration_authorizations",
                    "material_upload_authorizations",
                    "submission_authorizations"
                }) {
            jdbc.update(
                    "update "
                            + table
                            + " set revoked_at=current_timestamp where application_id=? and consumed_at is null and revoked_at is null",
                    id);
        }
        jdbc.update(
                "update preparation_execution_authorizations set expires_at=current_timestamp where application_id=? and begun_at is null and expires_at>current_timestamp",
                id);
        jdbc.update(
                "update supervised_browser_sessions set state='CANCELLED',command='CANCEL',command_version=command_version+1,ended_at=current_timestamp,last_seen_at=current_timestamp,terminal_classification='EXPLICIT_CANCELLATION',terminal_message='Supervised lifecycle cancelled for manual submission',terminal_observed_at=current_timestamp where application_id=? and ended_at is null",
                id);
        humans.resolveForManualSubmission(id);
        batches.projectManualSubmission(id);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            Thread.ofVirtual().start(() -> workers.stop(id));
                        }
                    });
        } else {
            workers.stop(id);
        }
    }
}

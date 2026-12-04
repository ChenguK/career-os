package com.chengukargbo.careeros.applications;

import com.chengukargbo.careeros.batch.ApplicationBatchService;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.HumanReviewService;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** Visibility tombstone only: job, company, submission and document evidence survive removal. */
@Service
@Transactional
public class TrackedEntryRemovalService {
    private final JdbcTemplate jdbc;
    private final ApplicationRepository applications;
    private final ApplicationBatchService batches;
    private final HumanReviewService humans;

    public TrackedEntryRemovalService(
            JdbcTemplate j,
            ApplicationRepository a,
            ApplicationBatchService b,
            HumanReviewService h) {
        jdbc = j;
        applications = a;
        batches = b;
        humans = h;
    }

    @Transactional(readOnly = true)
    public Set<Long> removedJobs() {
        return new HashSet<>(
                jdbc.queryForList(
                        "select job_opportunity_id from tracked_entry_removals", Long.class));
    }

    public void removeApplication(Long id) {
        var app = applications.findById(id).orElseThrow(() -> new ApplicationNotFoundException(id));
        removeJob(app.getJobOpportunity().getId());
    }

    public void removeJob(Long job) {
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from job_opportunities where id=?)",
                        Boolean.class,
                        job))) {
            throw new BusinessValidationException("Job opportunity not found");
        }
        jdbc.queryForObject(
                "select id from job_opportunities where id=? for update", Long.class, job);
        if (removedJobs().contains(job)) {
            return;
        }
        var ids =
                jdbc.queryForList(
                        "select id from applications where job_opportunity_id=? order by id",
                        Long.class,
                        job);
        ids.forEach(applications::lockForMaterialSelectionById);
        for (Long app : ids) {
            if (Boolean.TRUE.equals(
                    jdbc.queryForObject(
                            "select exists(select 1 from supervised_browser_sessions where application_id=? and ended_at is null and state in ('INITIALIZED','ACTIVE','WAITING_FOR_HUMAN','REVALIDATING'))",
                            Boolean.class,
                            app))) {
                throw new BusinessValidationException(
                        "End the supervised application session before removing this entry");
            }
        }
        for (Long app : ids) {
            if (Boolean.TRUE.equals(
                    jdbc.queryForObject(
                            "select exists(select 1 from application_batch_items where application_id=? and state='RUNNING')",
                            Boolean.class,
                            app))) {
                throw new BusinessValidationException(
                        "Pause processing at a safe boundary before removing this entry");
            }
        }
        for (Long app : ids) {
            batches.removeTrackedEntry(app);
            humans.resolveForTrackerRemoval(app);
        }
        jdbc.update(
                "insert into tracked_entry_removals(job_opportunity_id) values(?) on conflict do nothing",
                job);
    }
}

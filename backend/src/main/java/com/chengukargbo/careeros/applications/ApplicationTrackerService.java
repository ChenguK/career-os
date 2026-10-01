package com.chengukargbo.careeros.applications;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chengukargbo.careeros.applications.dto.ApplicationTrackerResponse;
import com.chengukargbo.careeros.applications.tracker.ApplicationTrackerPageResponse;
import com.chengukargbo.careeros.applications.tracker.ApplicationTrackerQuery;
import com.chengukargbo.careeros.applications.tracker.ApplicationTrackerQueryEngine;
import com.chengukargbo.careeros.jobs.JobOpportunity;
import com.chengukargbo.careeros.jobs.JobOpportunityNotFoundException;
import com.chengukargbo.careeros.jobs.JobOpportunityRepository;
import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import com.chengukargbo.careeros.applications.history.ApplicationStatusHistoryService;
import com.chengukargbo.careeros.applications.lock.ApplicationLockGuard;
import com.chengukargbo.careeros.humanreview.HumanReviewService;
import org.springframework.beans.factory.annotation.Autowired;

@Service
@Transactional(readOnly = true)
public class ApplicationTrackerService {

    private final JobOpportunityRepository jobRepository;
    private final ApplicationRepository applicationRepository;
    private final ApplicationTrackerQueryEngine queryEngine;
    private final ApplicationAutomationService automationService;
    private final ApplicationStatusHistoryService statusHistoryService;
    private final ApplicationLockGuard lockGuard;
    private final HumanReviewService humanReviewService;
    private com.chengukargbo.careeros.preparation.PreparationNextBoundaryService boundaries;
    @Autowired void setBoundaries(com.chengukargbo.careeros.preparation.PreparationNextBoundaryService value){boundaries=value;}

    @Autowired
    public ApplicationTrackerService(
        JobOpportunityRepository jobRepository,
        ApplicationRepository applicationRepository,
        ApplicationTrackerQueryEngine queryEngine,
        ApplicationAutomationService automationService,
        ApplicationStatusHistoryService statusHistoryService,
        ApplicationLockGuard lockGuard, HumanReviewService humanReviewService
    ) {
        this.jobRepository = jobRepository;
        this.applicationRepository = applicationRepository;
        this.queryEngine = queryEngine;
        this.automationService = automationService;
        this.statusHistoryService = statusHistoryService;
        this.lockGuard = lockGuard;
        this.humanReviewService = humanReviewService;
    }

    public ApplicationTrackerService(JobOpportunityRepository jobs,ApplicationRepository applications,
        ApplicationTrackerQueryEngine engine,ApplicationAutomationService automation,
        ApplicationStatusHistoryService history,ApplicationLockGuard locks) {
        this(jobs,applications,engine,automation,history,locks,null);
    }

    public List<ApplicationTrackerResponse> findAll() {
        Map<Long, Application> applicationsByJobId =
            applicationRepository.findAll()
                .stream()
                .collect(
                    Collectors.toMap(
                        application -> application
                            .getJobOpportunity()
                            .getId(),
                        Function.identity()
                    )
                );

        return jobRepository
            .findAllByOrderByPriorityAscCreatedAtDescIdDesc()
            .stream()
            .map(job -> trackerResponse(job, applicationsByJobId.get(job.getId())))
            .toList();
    }

    public ApplicationTrackerPageResponse findAll(
        ApplicationTrackerQuery query
    ) {
        return queryEngine.execute(findAll(), query);
    }

    public ApplicationTrackerResponse findByJobOpportunityId(
        Long jobOpportunityId
    ) {
        JobOpportunity job = jobRepository.findById(jobOpportunityId)
            .orElseThrow(
                () -> new JobOpportunityNotFoundException(jobOpportunityId)
            );
        Application application = applicationRepository
            .findByJobOpportunityId(jobOpportunityId)
            .orElse(null);

        return trackerResponse(job, application);
    }

    private ApplicationTrackerResponse trackerResponse(JobOpportunity job, Application application) {
        if (application == null) return ApplicationTrackerResponse.from(job, null);
        var human = humanReviewService == null ? HumanReviewService.Summary.empty() : humanReviewService.summary(application.getId());
        return ApplicationTrackerResponse.from(
            job,
            application,
            automationService.findExistingState(application.getId()),
            statusHistoryService.latestEventForStatus(application.getId(), application.getStatus()),
            lockGuard.state(application.getId()),human.compactStatus(),human.detail(),human.pendingCount(),boundaries==null?null:boundaries.project(application.getId())
        );
    }
}

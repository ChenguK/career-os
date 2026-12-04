package com.chengukargbo.careeros.applications;

import com.chengukargbo.careeros.applications.dto.ApplicationTrackerResponse;
import com.chengukargbo.careeros.applications.tracker.ApplicationTrackerPageResponse;
import com.chengukargbo.careeros.applications.tracker.ApplicationTrackerQuery;
import com.chengukargbo.careeros.jobs.RemoteType;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/applications/tracker")
public class ApplicationTrackerController {

    private final ApplicationTrackerService trackerService;

    @GetMapping("/needs-you-queue")
    public List<ApplicationTrackerResponse> needsYouQueue() {
        return trackerService.needsYouQueue();
    }

    @GetMapping("/needs-you-queue/completion")
    public List<ApplicationTrackerResponse> completionQueue() {
        return trackerService.completionQueue();
    }

    @org.springframework.web.bind.annotation.PostMapping("/needs-you-queue/{applicationId}/claim")
    public ApplicationTrackerService.CompletionClaim claimCompletionTask(
            @PathVariable Long applicationId) {
        return trackerService.claimCompletionTask(applicationId);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private TrackedEntryRemovalService removals;

    @org.springframework.web.bind.annotation.DeleteMapping("/jobs/{jobOpportunityId}")
    @org.springframework.web.bind.annotation.ResponseStatus(
            org.springframework.http.HttpStatus.NO_CONTENT)
    public void removeJob(@PathVariable Long jobOpportunityId) {
        removals.removeJob(jobOpportunityId);
    }

    public ApplicationTrackerController(ApplicationTrackerService trackerService) {
        this.trackerService = trackerService;
    }

    @GetMapping
    public ApplicationTrackerPageResponse findAll(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) List<ApplicationStatus> statuses,
            @RequestParam(required = false) List<Short> priorities,
            @RequestParam(required = false) List<RemoteType> remoteTypes,
            @RequestParam(required = false) Long companyId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate applicationDateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate applicationDateTo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate datePostedFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate datePostedTo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate followUpDateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate followUpDateTo,
            @RequestParam(defaultValue = "priority") String sort,
            @RequestParam(defaultValue = "asc") String direction,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "false") boolean needsMe) {
        return trackerService.findAll(
                new ApplicationTrackerQuery(
                        search,
                        statuses,
                        priorities,
                        remoteTypes,
                        companyId,
                        applicationDateFrom,
                        applicationDateTo,
                        datePostedFrom,
                        datePostedTo,
                        followUpDateFrom,
                        followUpDateTo,
                        sort,
                        direction,
                        page,
                        size,
                        needsMe));
    }

    @GetMapping("/jobs/{jobOpportunityId}")
    public ApplicationTrackerResponse findByJobOpportunityId(@PathVariable Long jobOpportunityId) {
        return trackerService.findByJobOpportunityId(jobOpportunityId);
    }
}

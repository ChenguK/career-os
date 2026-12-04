package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.humanreview.HumanReviewService;
import com.chengukargbo.careeros.writing.WritingWorkspaceService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Executes only local CareerOS-owned work. Never uploads or submits. */
@Service
public class PreparationOwnedWorkService {
    private PreparationAuthorityService eligibility;

    @org.springframework.beans.factory.annotation.Autowired
    void eligibility(PreparationAuthorityService value) {
        eligibility = value;
    }

    private final PreparationNextBoundaryService boundaries;
    private final HumanReviewService humans;
    private final WritingWorkspaceService writing;

    public PreparationOwnedWorkService(
            PreparationNextBoundaryService boundaries,
            HumanReviewService humans,
            WritingWorkspaceService writing) {
        this.boundaries = boundaries;
        this.humans = humans;
        this.writing = writing;
    }

    @Transactional
    public PreparationNextBoundaryService.Boundary prepareDelegated(
            Long app, Runnable revalidate, java.util.function.Consumer<String> audit) {
        if (eligibility != null) {
            eligibility.requireEligible(app);
        }
        revalidate.run();
        humans.reconcileQueue(app);
        var task = humans.localWritingTask(app);
        var workspace = writing.open(app, task.id());
        var result = writing.completeDelegated(app, workspace.id(), revalidate, audit);
        if (result.completed()) {
            humans.resolveDelegatedWriting(app, task.id());
            return boundaries.get(app);
        }
        return new PreparationNextBoundaryService.Boundary(
                "WRITING",
                "REVIEW",
                "COVER_LETTER_WRITING_REVIEW_REQUIRED",
                result.reason(),
                "USER",
                true,
                "Review writing",
                "LOCAL_WRITING",
                "PAUSE");
    }

    @Transactional
    public PreparationNextBoundaryService.Boundary prepare(Long app) {
        if (eligibility != null) {
            eligibility.evaluate(app);
        }
        var boundary = boundaries.get(app);
        if (!"CAREEROS".equals(boundary.owner()) || !"WRITING_GENERATION".equals(boundary.kind())) {
            return boundary;
        }
        humans.reconcileQueue(app);
        var task = humans.localWritingTask(app);
        var workspace = writing.open(app, task.id());
        if (workspace.firstGeneratedDraft() == null && workspace.aiGenerationAvailable()) {
            writing.generateDraft(app, workspace.id());
        }
        return boundaries.get(app);
    }
}

package com.chengukargbo.careeros.batch;

import com.chengukargbo.careeros.humanreview.AutomationBatch;

import java.time.OffsetDateTime;
import java.util.*;

public final class ApplicationBatchDtos {
    private ApplicationBatchDtos() {}

    public record CreateRequest(
            List<Long> applicationIds,
            boolean preparationAuthorized,
            boolean submissionAuthorized,
            boolean writingAuthorized,
            Boolean retryPreparation) {
        public CreateRequest(
                List<Long> ids, boolean preparation, boolean submission, boolean writing) {
            this(ids, preparation, submission, writing, false);
        }

        public CreateRequest(List<Long> ids, boolean preparation) {
            this(ids, preparation, false, false, false);
        }

        public CreateRequest(List<Long> ids, boolean preparation, boolean submission) {
            this(ids, preparation, submission, false, false);
        }
    }

    public record ReportRequest(
            String claimToken,
            ApplicationBatchItem.State state,
            ApplicationBatchItem.CompactReason compactReason,
            String resultCode,
            String safeReason,
            String humanCategory) {}

    public record PreviewIssue(Long applicationId, String position, List<String> reasons) {}

    public record PreviewResume(
            Long applicationId, String position, String filename, boolean proposed) {}

    public record Preview(
            int selected,
            int eligible,
            int alreadyApplied,
            int blockedBeforeProvider,
            int likelyHumanReview,
            List<PreviewIssue> issues,
            List<PreviewResume> resumes) {
        public Preview(
                int selected,
                int eligible,
                int alreadyApplied,
                int blockedBeforeProvider,
                int likelyHumanReview,
                List<PreviewIssue> issues) {
            this(
                    selected,
                    eligible,
                    alreadyApplied,
                    blockedBeforeProvider,
                    likelyHumanReview,
                    issues,
                    List.of());
        }

        public Preview(
                int selected,
                int eligible,
                int alreadyApplied,
                int blockedBeforeProvider,
                int likelyHumanReview) {
            this(
                    selected,
                    eligible,
                    alreadyApplied,
                    blockedBeforeProvider,
                    likelyHumanReview,
                    List.of(),
                    List.of());
        }
    }

    public record Item(
            Long id,
            Long applicationId,
            int queueOrder,
            String state,
            String compactReason,
            String resultCode,
            String safeReason,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            com.chengukargbo.careeros.preparation.PreparationNextBoundaryService.Boundary
                    nextBoundary,
            String outcomeCategory) {
        static Item from(ApplicationBatchItem i) {
            return new Item(
                    i.getId(),
                    i.getApplicationId(),
                    i.getQueueOrder(),
                    i.getState().name(),
                    i.getCompactReason() == null ? null : i.getCompactReason().name(),
                    i.getResultCode(),
                    i.getSafeReason(),
                    i.getStartedAt(),
                    i.getCompletedAt(),
                    null,
                    ApplicationBatchOutcome.classify(i, false, false, false));
        }

        static Item from(
                ApplicationBatchItem i,
                com.chengukargbo.careeros.preparation.PreparationNextBoundaryService.Boundary
                        boundary) {
            var v = from(i);
            return new Item(
                    v.id(),
                    v.applicationId(),
                    v.queueOrder(),
                    v.state(),
                    v.compactReason(),
                    v.resultCode(),
                    v.safeReason(),
                    v.startedAt(),
                    v.completedAt(),
                    boundary,
                    v.outcomeCategory());
        }
    }

    public static Item outcome(Item i, String outcome) {
        return new Item(
                i.id(),
                i.applicationId(),
                i.queueOrder(),
                i.state(),
                i.compactReason(),
                i.resultCode(),
                i.safeReason(),
                i.startedAt(),
                i.completedAt(),
                i.nextBoundary(),
                outcome);
    }

    public record Progress(
            long total,
            long queued,
            long running,
            long waitingForHuman,
            long readyForSubmission,
            long completed,
            long submitted,
            long skipped,
            long blocked,
            long failed,
            long processed) {}

    public record Batch(
            Long id,
            String state,
            String humanAvailabilityMode,
            boolean pauseRequested,
            OffsetDateTime createdAt,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            Preview preview,
            Progress progress,
            List<Item> items) {}

    public record Claim(Long batchId, Item item, String claimToken, OffsetDateTime expiresAt) {}

    public static Batch view(AutomationBatch b, List<ApplicationBatchItem> items, Preview preview) {
        return view(b, items, preview, id -> null);
    }

    public static Batch view(
            AutomationBatch b,
            List<ApplicationBatchItem> items,
            Preview preview,
            java.util.function.Function<
                            Long,
                            com.chengukargbo.careeros.preparation.PreparationNextBoundaryService
                                    .Boundary>
                    projection) {
        return new Batch(
                b.getId(),
                b.getStatus().name(),
                b.getHumanAvailabilityMode().name(),
                b.isPauseRequested(),
                b.getCreatedAt(),
                b.getStartedAt(),
                b.getCompletedAt(),
                preview,
                progress(items),
                items.stream()
                        .map(i -> Item.from(i, projection.apply(i.getApplicationId())))
                        .toList());
    }

    static Progress progress(List<ApplicationBatchItem> v) {
        return new Progress(
                v.size(),
                count(v, "QUEUED"),
                count(v, "RUNNING"),
                count(v, "WAITING_FOR_HUMAN"),
                count(v, "READY_FOR_SUBMISSION"),
                count(v, "COMPLETED"),
                count(v, "SUBMITTED"),
                count(v, "SKIPPED"),
                count(v, "BLOCKED"),
                count(v, "FAILED"),
                v.stream()
                        .filter(
                                i ->
                                        i.getState() != ApplicationBatchItem.State.QUEUED
                                                && i.getState()
                                                        != ApplicationBatchItem.State.RUNNING)
                        .count());
    }

    private static long count(List<ApplicationBatchItem> v, String s) {
        return v.stream().filter(i -> i.getState().name().equals(s)).count();
    }
}

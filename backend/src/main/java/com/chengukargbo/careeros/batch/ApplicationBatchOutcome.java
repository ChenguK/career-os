package com.chengukargbo.careeros.batch;

/** Read-only outcome projection. Never grants authority or changes lifecycle state. */
final class ApplicationBatchOutcome {
    private ApplicationBatchOutcome() {}

    static String classify(
            ApplicationBatchItem item, boolean confirmed, boolean assisted, boolean uncertain) {
        String code = item.getResultCode() == null ? "" : item.getResultCode();
        if (uncertain) {
            return "SUBMISSION_UNCERTAIN";
        }
        if (confirmed && item.getState() == ApplicationBatchItem.State.SUBMITTED) {
            return assisted ? "CONFIRMED_WITH_ASSISTANCE" : "CONFIRMED_AUTONOMOUS";
        }
        if (code.equals("JOB_ELIGIBILITY_CONFLICT")) {
            return "ELIGIBILITY_BLOCKED";
        }
        if (code.equals("PROVIDER_SUBMISSION_UNSUPPORTED")) {
            return "UNSUPPORTED_PROVIDER";
        }
        if (java.util.Set.of(
                        "BATCH_AUTHORIZATION_EXPIRED",
                        "SUBMISSION_AUTHORITY_REQUIRED",
                        "PREPARATION_APPROVAL_REQUIRED")
                .contains(code)) {
            return "AUTHORIZATION_REQUIRED";
        }
        if (item.getState() == ApplicationBatchItem.State.WAITING_FOR_HUMAN) {
            return "NEEDS_YOU";
        }
        if (item.getState() == ApplicationBatchItem.State.FAILED) {
            return "TECHNICAL_FAILURE";
        }
        // Legacy SUBMITTED rows without operation evidence do not prove autonomy.
        return "OTHER";
    }
}

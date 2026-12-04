package com.chengukargbo.careeros.writing;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import java.util.Objects;

/** No approval of an ancestor may authorize a document from its edited successor. */
final class WritingApprovalPolicy {
    private WritingApprovalPolicy() {}

    static void eligible(WritingRevision revision) {
        if (revision.getWritingContent() != null
                && revision.getWritingContent().getRequestType()
                        == WritingContent.RequestType.STANDARD_COVER_LETTER
                && !WritingReviewRules.substantiveBody(revision.getContent())) {
            throw new BusinessValidationException(
                    "Add a substantive cover-letter body before approving or selecting this document. Generate a draft, choose a basic draft, or write your own.");
        }
        if (revision.getWritingContent() != null
                && revision.getWritingContent().getAiPolicy()
                        == WritingContent.AiPolicy.AI_PROHIBITED
                && revision.getAuthorship() != WritingRevision.Authorship.USER_AUTHORED) {
            throw new BusinessValidationException(
                    "This employer requires applicant-written responses. Start an independent applicant-written version; this version is not verified as entirely written by you.");
        }
    }

    static void render(WritingRevision revision) {
        eligible(revision);
        if (revision.getStatus() != WritingRevision.Status.APPROVED) {
            throw new BusinessValidationException(
                    "Use this draft to approve its wording before generating a document");
        }
    }

    static void select(WritingRevision current, WritingRevision artifactRevision) {
        render(current);
        if (!Objects.equals(current.getId(), artifactRevision.getId())) {
            throw new BusinessValidationException(
                    "This document belongs to an older writing revision. Generate a document from the current approved revision");
        }
    }
}

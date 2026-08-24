package com.chengukargbo.careeros.preparation;

import java.time.OffsetDateTime;
import java.util.List;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

public final class ManualReviewContinuationDtos {
    private ManualReviewContinuationDtos(){}
    public record AuthorizeTextRestorationRequest(@NotNull Long sessionId,
        @NotNull Long preparationApprovalId,@NotNull Long approvedFieldPlanId,
        @AssertTrue(message="Explicit restoration acknowledgement is required") boolean acknowledged){}
    public record RestorationItem(String externalId,String canonicalKey,String inputType){}
    public record TextRestorationResponse(Long id,Long applicationId,Long sessionId,Long snapshotId,
        String snapshotFingerprint,Long preparationApprovalId,int approvalVersion,String approvedPlanHash,
        Long approvedFieldPlanId,int expectedFieldCount,String status,String operation,
        OffsetDateTime issuedAt,OffsetDateTime expiresAt,boolean refillAuthorized,
        boolean uploadAuthorized,boolean contextualAnswerAuthorized,boolean submissionAuthorized,
        List<RestorationItem> items){}
}

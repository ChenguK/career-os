package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.AssertTrue;

import java.time.OffsetDateTime;

public final class LegacyPreparationExecutionReconciliationDtos {
    private LegacyPreparationExecutionReconciliationDtos() {}

    public record Request(
            @AssertTrue(
                            message =
                                    "Historical provider-state uncertainty must be explicitly acknowledged")
                    boolean acknowledgeHistoricalProviderStateUnknown) {}

    public record Response(
            Long id,
            Long applicationId,
            Long sessionId,
            Long preparationApprovalId,
            Long executionAuthorizationId,
            Long approvedFieldPlanId,
            String classification,
            int observedFieldResultCount,
            OffsetDateTime acknowledgedAt,
            String sessionState,
            boolean authorizationConsumed,
            boolean executionAttemptFabricated) {}
}

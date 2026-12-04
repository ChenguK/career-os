package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.preparation.ObservationDtos.SnapshotInput;

import java.time.OffsetDateTime;
import java.util.List;

public final class ProviderDiscoveryDtos {
    private ProviderDiscoveryDtos() {}

    public record AuthorizeRequest(
            Long preparationSessionId,
            Long predecessorSnapshotId,
            List<String> authorizedGroupIds,
            int maximumStructuralInstantiations,
            boolean acknowledged) {}

    public record CompleteRequest(
            SnapshotInput observation,
            String structuralEvidenceJson,
            boolean structuralMutationRetained,
            boolean revertedAndVerified,
            int structuralInstantiationCount,
            int answerMutationCount,
            int materialInteractionCount,
            int submissionInteractionCount) {}

    public record FailRequest(
            String failureCode, String structuralEvidenceJson, boolean structuralMutationRetained) {
        public FailRequest(String failureCode) {
            this(failureCode, null, false);
        }
    }

    public record View(
            Long authorizationId,
            Long applicationId,
            Long preparationSessionId,
            Long predecessorSnapshotId,
            List<String> authorizedGroupIds,
            int maximumStructuralInstantiations,
            String status,
            OffsetDateTime authorizedAt,
            OffsetDateTime expiresAt,
            Long successorSnapshotId,
            boolean navigationAuthorized,
            boolean inspectionAuthorized,
            boolean disclosureDiscoveryAuthorized,
            boolean repeatableGroupDiscoveryAuthorized,
            boolean answerMutationAuthorized,
            boolean materialAccessAuthorized,
            boolean captchaAuthorized,
            boolean authenticationChangeAuthorized,
            boolean submissionAuthorized) {}
}

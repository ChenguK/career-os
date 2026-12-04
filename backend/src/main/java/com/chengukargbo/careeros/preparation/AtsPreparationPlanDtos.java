package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.preparation.QuestionMappingEnums.MappingState;

import java.util.List;

public final class AtsPreparationPlanDtos {
    private AtsPreparationPlanDtos() {}

    public enum ItemKind {
        QUESTION,
        UPLOAD
    }

    public enum ItemStatus {
        READY,
        NEEDS_MAPPING,
        NEEDS_ANSWER,
        NEEDS_PROFILE_INFORMATION,
        INTENTIONALLY_UNMAPPED,
        OPTIONAL_UNRESOLVED,
        BLOCKED_AUTHORITY,
        UNSUPPORTED
    }

    public record Item(
            ItemKind kind,
            String externalId,
            String label,
            boolean required,
            String inputType,
            String canonicalKey,
            MappingState mappingState,
            String authoritySource,
            ItemStatus status,
            boolean blocker,
            String safeValue,
            Long artifactId,
            String artifactName,
            String explanation,
            int displayOrder,
            SelectionExecutionBinding selectionBinding) {
        public Item(
                ItemKind kind,
                String externalId,
                String label,
                boolean required,
                String inputType,
                String canonicalKey,
                MappingState mappingState,
                String authoritySource,
                ItemStatus status,
                boolean blocker,
                String safeValue,
                Long artifactId,
                String artifactName,
                String explanation,
                int displayOrder) {
            this(
                    kind,
                    externalId,
                    label,
                    required,
                    inputType,
                    canonicalKey,
                    mappingState,
                    authoritySource,
                    status,
                    blocker,
                    safeValue,
                    artifactId,
                    artifactName,
                    explanation,
                    displayOrder,
                    null);
        }
    }

    public record Summary(
            int totalActiveObservedInputs,
            int requiredCount,
            int optionalCount,
            int readyRequired,
            int blockedRequired,
            int optionalUnresolved,
            int intentionallyUnmapped,
            boolean automationReady,
            List<String> blockers) {}

    public record Response(
            Long applicationId,
            Long snapshotId,
            String snapshotFingerprint,
            List<Item> items,
            Summary summary) {}
}

package com.chengukargbo.careeros.preparation;

import java.util.Set;

/** Provider-neutral executable membership for immutable preparation approval items. */
final class PreparationExecutableItemPolicy {
    private static final Set<String> SUPPORTED_QUESTION_TYPES = Set.of(
        "TEXT", "BOOLEAN", "NUMBER", "SINGLE_SELECT"
    );

    private PreparationExecutableItemPolicy() {}

    static boolean isApprovedReadyQuestion(PreparationApprovalItem item) {
        return "QUESTION".equals(item.getItemKind())
            && "READY".equals(item.getReadinessState())
            && !item.isBlocking()
            && item.getApprovedValue() != null
            && SUPPORTED_QUESTION_TYPES.contains(item.getInputType());
    }

    static boolean isExecutableQuestion(PreparationApprovalItem item) {
        return isApprovedReadyQuestion(item)
            && item.getExternalId() != null
            && !item.getExternalId().isBlank()
            && !item.getExternalId().startsWith("survey:");
    }
}

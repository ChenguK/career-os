package com.chengukargbo.careeros.preparation;

import java.util.Objects;
import java.util.Set;

/** Provider-neutral executable membership for immutable preparation approval items. */
final class PreparationExecutableItemPolicy {
    private static final Set<String> SUPPORTED_QUESTION_TYPES =
            Set.of("TEXT", "BOOLEAN", "NUMBER", "SINGLE_SELECT");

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
                && (item.getSelectionBinding() != null
                        ? validBinding(item)
                        : !item.getExternalId().startsWith("survey:"));
    }

    private static boolean validBinding(PreparationApprovalItem item) {
        try {
            var binding = item.getSelectionBinding();
            if (binding == null
                    || !"APPLICATION_APPROVED_SELECTION".equals(item.getAuthoritySource())) {
                return false;
            }
            binding.validate();
            var node = new tools.jackson.databind.ObjectMapper().readTree(item.getApprovedValue());
            boolean value =
                    "SKIP".equals(binding.disposition())
                            ? node.isNull()
                            : node.isObject()
                                    && Objects.equals(
                                            node.path("externalOptionId").asString(),
                                            binding.selectedOptionId())
                                    && Objects.equals(
                                            node.path("value").asString(), binding.selectedValue());
            return value
                    && binding.canonicalId().equals(item.getExternalId())
                    && binding.inputType().equals(item.getInputType())
                    && binding.required() == item.isRequired();
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}

package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ObservationDtos.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

final class CustomObservationContracts {
    private CustomObservationContracts() {}

    static String validateAndSerialize(SnapshotInput input) {
        var c = input.customContract();
        if (c == null) {
            return null;
        }
        if (!id(c.contractVersion())
                || !id(c.formExternalId())
                || !id(c.finalizationIdentity())
                || c.controls() == null
                || c.controls().isEmpty()
                || c.controls().size() > 200
                || c.groups() == null
                || c.groups().size() > 50
                || c.validationErrorCount() < 0
                || c.validationErrorCount() > 200) {
            throw invalid();
        }
        Map<String, Boolean> required = new HashMap<>();
        input.questions().forEach(q -> required.put(q.externalQuestionId(), q.required()));
        input.materialRequirements()
                .forEach(
                        m -> {
                            if (required.put(m.externalFieldId(), m.required()) != null) {
                                throw invalid();
                            }
                        });
        Set<String> ids = new HashSet<>();
        for (var control : c.controls()) {
            if (!id(control.externalId())
                    || !ids.add(control.externalId())
                    || !required.containsKey(control.externalId())
                    || control.requiredness() == null
                    || control.requiredness() == Requiredness.UNKNOWN) {
                throw invalid();
            }
            boolean r = control.requiredness() == Requiredness.REQUIRED;
            if (control.requiredness() == Requiredness.CONDITIONAL) {
                var condition = control.condition();
                if (condition == null
                        || !id(condition.externalFieldId())
                        || !id(condition.externalOptionId())
                        || input.questions().stream()
                                .noneMatch(
                                        q ->
                                                q.externalQuestionId()
                                                                .equals(condition.externalFieldId())
                                                        && q.options() != null
                                                        && q.options().stream()
                                                                .anyMatch(
                                                                        o ->
                                                                                o.externalOptionId()
                                                                                        .equals(
                                                                                                condition
                                                                                                        .externalOptionId())))) {
                    throw invalid();
                }
                r = condition.active();
            } else if (control.condition() != null) {
                throw invalid();
            }
            if (required.get(control.externalId()) != r) {
                throw invalid();
            }
            var material =
                    input.materialRequirements().stream()
                            .filter(m -> m.externalFieldId().equals(control.externalId()))
                            .findFirst();
            if (material.isPresent()
                    && (control.multiple() == null
                            || material.get().acceptTypes() == null
                            || material.get().acceptTypes().isBlank())) {
                throw invalid();
            }
            if (control.maxFileSize() != null
                    && (material.isEmpty()
                            || control.maxFileSize() <= 0
                            || control.maxFileSize() > 2147483647L)) {
                throw invalid();
            }
        }
        if (!ids.equals(required.keySet())) {
            throw invalid();
        }
        Set<String> groups = new HashSet<>();
        for (var group : c.groups()) {
            if (!id(group.externalGroupId())
                    || !groups.add(group.externalGroupId())
                    || group.childExternalIds() == null
                    || new HashSet<>(group.childExternalIds()).size()
                            != group.childExternalIds().size()
                    || !ids.containsAll(group.childExternalIds())) {
                throw invalid();
            }
        }
        for (var control : c.controls()) {
            if (control.groupId() != null
                    && (!groups.contains(control.groupId())
                            || c.groups().stream()
                                    .noneMatch(
                                            g ->
                                                    g.externalGroupId().equals(control.groupId())
                                                            && g.childExternalIds()
                                                                    .contains(
                                                                            control
                                                                                    .externalId())))) {
                throw invalid();
            }
        }
        try {
            return new ObjectMapper().writeValueAsString(c);
        } catch (Exception e) {
            throw invalid();
        }
    }

    private static boolean id(String value) {
        return value != null && !value.isBlank() && value.length() <= 200;
    }

    private static BusinessValidationException invalid() {
        return new BusinessValidationException(
                "Custom observation requiredness or identity contract is unresolved");
    }
}

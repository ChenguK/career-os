package com.chengukargbo.careeros.writing;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

/** Read-only source projection. A superseded parent is not automatically the source of a new draft. */
public final class WritingRevisionProvenance {
    public record Source(
            String kind,
            String provider,
            String model,
            Long originRevisionId,
            int originRevisionNumber,
            Long parentRevisionId,
            boolean userEdited,
            boolean automaticRevision,
            String firstAssistedDraft,
            List<String> criticFindings,
            String criticTarget) {}

    public static Source resolve(
            WritingRevision current, List<WritingRevision> history, ObjectMapper json) {
        Map<Long, WritingRevision> byId = new HashMap<>();
        history.forEach(r -> byId.put(r.getId(), r));
        WritingRevision origin = current;
        Set<Long> visited = new HashSet<>();
        boolean edited = false;
        while (origin.getAuthorship() == WritingRevision.Authorship.AI_GENERATED_USER_EDITED
                || origin.getAuthorship() == WritingRevision.Authorship.USER_EDITED) {
            edited = true;
            if (origin.getParentId() == null || !visited.add(origin.getId())) {
                break;
            }
            WritingRevision parent = byId.get(origin.getParentId());
            if (parent == null
                    || parent.getWritingContent() != current.getWritingContent()
                            && !Objects.equals(
                                    parent.getWritingContent().getId(),
                                    current.getWritingContent().getId())) {
                break;
            }
            origin = parent;
        }
        String kind = "UNKNOWN", provider = null, model = null, first = null;
        boolean revised = false;
        List<String> findings = new ArrayList<>();
        String target = null;
        if (origin.getGenerationEvidenceJson() != null) {
            try {
                var evidence = json.readTree(origin.getGenerationEvidenceJson());
                if ("SYSTEM_TEMPLATE".equals(evidence.path("origin").asText())) {
                    kind = "SYSTEM_TEMPLATE";
                }
                if (evidence.path("provider").isString()
                        && evidence.path("model").isString()
                        && !evidence.path("provider").asText().isBlank()
                        && !evidence.path("model").asText().isBlank()) {
                    kind = "ASSISTED";
                    provider = evidence.path("provider").asText();
                    model = evidence.path("model").asText();
                    revised = evidence.path("automaticRevision").asBoolean();
                    if (evidence.path("firstDraft").path("text").isString()) {
                        first = evidence.path("firstDraft").path("text").asText();
                    }
                    if (evidence.path("critic").path("criticFindings").isArray()) {
                        evidence.path("critic")
                                .path("criticFindings")
                                .forEach(v -> findings.add(v.asText()));
                        target = "FIRST_ASSISTED_DRAFT";
                    }
                } else if (evidence.path("writingSource")
                        .asText()
                        .startsWith("CareerOS deterministic cover-letter composer")) {
                    kind = "BASIC";
                }
            } catch (Exception ignored) {
                /* Corrupt or legacy evidence is unknown, never guessed from the current provider setting. */
            }
        } else if (origin.getAuthorship() == WritingRevision.Authorship.USER_AUTHORED) {
            kind = "USER_AUTHORED";
        } else if (origin.getAuthorship() == WritingRevision.Authorship.IMPORTED) {
            kind = "IMPORTED";
        }
        return new Source(
                kind,
                provider,
                model,
                origin.getId(),
                origin.getNumber(),
                current.getParentId(),
                edited,
                revised,
                first,
                List.copyOf(findings),
                target);
    }

    private WritingRevisionProvenance() {}
}

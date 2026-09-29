package com.chengukargbo.careeros.preparation;

import java.util.*;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

/** Computes review eligibility only from durable observation evidence. */
@Service
public class FinalReviewCompletenessService {
    static final String UNRESOLVED_REPEATABLE_GROUP =
        "Additional provider questions were encountered but are not represented in CareerOS. Complete those questions before final review can be confirmed.";
    private final ObjectMapper json;

    public FinalReviewCompletenessService(ObjectMapper json) { this.json = json; }

    public List<String> blockers(FormObservationSnapshot snapshot) {
        String contract = snapshot.getCustomContractJson();
        if (contract == null || contract.isBlank()) return List.of();
        try {
            var groups = json.readTree(contract).path("groups");
            if (!groups.isArray()) return List.of();
            for (var group : groups) {
                if (group.path("repeatable").asBoolean(false)
                    && group.path("childExternalIds").isArray()
                    && group.path("childExternalIds").isEmpty()) {
                    return List.of(UNRESOLVED_REPEATABLE_GROUP);
                }
            }
            return List.of();
        } catch (Exception ignored) {
            return List.of("CareerOS cannot verify that every provider question is represented in this review.");
        }
    }
}

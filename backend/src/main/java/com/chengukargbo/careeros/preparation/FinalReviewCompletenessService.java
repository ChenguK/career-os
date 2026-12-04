package com.chengukargbo.careeros.preparation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

/** Computes review eligibility only from durable observation evidence. */
@Service
public class FinalReviewCompletenessService {
    static final String UNRESOLVED_REPEATABLE_GROUP =
            "Additional provider questions were encountered but are not represented in CareerOS. Complete those questions before final review can be confirmed.";
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;

    public FinalReviewCompletenessService(ObjectMapper json) {
        this(json, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public FinalReviewCompletenessService(ObjectMapper json, JdbcTemplate jdbc) {
        this.json = json;
        this.jdbc = jdbc;
    }

    public List<String> blockers(FormObservationSnapshot snapshot) {
        String contract = snapshot.getCustomContractJson();
        if (contract == null || contract.isBlank()) {
            return List.of();
        }
        try {
            var groups = json.readTree(contract).path("groups");
            if (!groups.isArray()) {
                return List.of();
            }
            for (var group : groups) {
                if (group.path("repeatable").asBoolean(false)
                        && group.path("childExternalIds").isArray()
                        && group.path("childExternalIds").isEmpty()) {
                    String externalGroupId = group.path("externalGroupId").asText("");
                    if (jdbc != null
                            && !externalGroupId.isBlank()
                            && Boolean.TRUE.equals(
                                    jdbc.queryForObject(
                                            """
                        select exists(select 1 from human_provider_input_boundaries b
                          where b.application_id=? and b.preparation_session_id=? and b.snapshot_id=?
                            and b.external_group_id=? and b.state='COMPLETED'
                            and b.validation_outcome='HUMAN_COMPLETED_PROVIDER_OPAQUE'
                            and b.completion_disposition in ('COMPLETED_DIRECTLY','INTENTIONALLY_LEFT_UNUSED')
                            and b.semantic_content_validated=false)""",
                                            Boolean.class,
                                            snapshot.getFormTarget().getApplication().getId(),
                                            snapshot.getPreparationSession().getId(),
                                            snapshot.getId(),
                                            externalGroupId))) {
                        continue;
                    }
                    return List.of(UNRESOLVED_REPEATABLE_GROUP);
                }
            }
            return List.of();
        } catch (Exception ignored) {
            return List.of(
                    "CareerOS cannot verify that every provider question is represented in this review.");
        }
    }
}

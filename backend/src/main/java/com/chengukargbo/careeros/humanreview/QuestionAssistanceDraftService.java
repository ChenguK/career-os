package com.chengukargbo.careeros.humanreview;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;

/** Immutable first generated suggestion. Edited answers are stored separately by preparation. */
@Service
public class QuestionAssistanceDraftService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public QuestionAssistanceDraftService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public QuestionAssistanceService.Packet preserve(
            Long applicationId, QuestionAssistanceService.Packet packet) {
        if (packet.suggestion() == null) {
            return packet;
        }
        try {
            jdbc.update(
                    "insert into question_assistance_drafts(application_id,task_id,packet_json) values(?,?,?) on conflict(task_id) do nothing",
                    applicationId,
                    packet.taskId(),
                    json.writeValueAsString(packet));
            return jdbc.queryForObject(
                    "select id,packet_json from question_assistance_drafts where application_id=? and task_id=?",
                    (row, index) -> {
                        var original =
                                json.readValue(
                                        row.getString("packet_json"),
                                        QuestionAssistanceService.Packet.class);
                        return original.provenance(
                                original.missingFacts(),
                                original.writingSource(),
                                row.getLong("id"));
                    },
                    applicationId,
                    packet.taskId());
        } catch (Exception failure) {
            throw new IllegalStateException(
                    "First assistance draft could not be preserved", failure);
        }
    }
}

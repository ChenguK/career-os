package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.QuestionMappingEnums.MappingEventType;
import static com.chengukargbo.careeros.preparation.QuestionMappingEnums.MappingState;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
class ObservedQuestionMappingPostgresTest {
    private static final String EXTERNAL_QUESTION_ID = "test-intentional-unmap";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObservedQuestionMappingService service;
    @Autowired private ObservedQuestionMappingRepository mappings;
    @Autowired private ObservedQuestionMappingHistoryRepository history;

    @Test
    void allSupportedStatesFitTheBoundedPostgresColumn() {
        var lengths = jdbc.queryForMap("""
            SELECT
                (SELECT character_maximum_length
                 FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name = 'observed_question_mappings'
                   AND column_name = 'mapping_state') AS mapping_state_length,
                (SELECT character_maximum_length
                 FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name = 'observed_question_mapping_history'
                   AND column_name = 'event_type') AS event_type_length
            """);
        Integer mappingStateLength = (Integer) lengths.get("mapping_state_length");
        Integer eventTypeLength = (Integer) lengths.get("event_type_length");

        assertThat(mappingStateLength).isEqualTo(40);
        assertThat(eventTypeLength).isEqualTo(40);
        assertThat(Arrays.stream(MappingState.values()).map(Enum::name))
            .containsExactlyInAnyOrder(
                "UNCONFIRMED", "CONFIRMED", "INTENTIONALLY_UNMAPPED", "REVOKED")
            .allSatisfy(value -> assertThat(value.length())
                .isLessThanOrEqualTo(mappingStateLength));
        assertThat(Arrays.stream(MappingEventType.values()).map(Enum::name))
            .allSatisfy(value -> assertThat(value.length())
                .isLessThanOrEqualTo(eventTypeLength));
    }

    @Test
    void intentionallyUnmappedCommitsWithAuditAndRecalculatesReadiness() {
        Fixture fixture = createFixture();
        try {
            var response = service.intentionallyUnmap(fixture.applicationId(),
                new QuestionMappingDtos.IntentionallyUnmapRequest(EXTERNAL_QUESTION_ID));

            assertThat(response.mappingState()).isEqualTo(MappingState.INTENTIONALLY_UNMAPPED);

            var reloaded = mappings.findById(response.id()).orElseThrow();
            assertThat(reloaded.getMappingState()).isEqualTo(MappingState.INTENTIONALLY_UNMAPPED);
            assertThat(reloaded.getCanonicalQuestionKey()).isNull();

            assertThat(history.findByMappingIdOrderByOccurredAtAscIdAsc(response.id()))
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.getEventType()).isEqualTo(MappingEventType.INTENTIONALLY_UNMAPPED);
                    assertThat(event.getCanonicalQuestionKey()).isNull();
                    assertThat(event.isUserConfirmed()).isTrue();
                });

            assertThat(jdbc.queryForObject(
                "SELECT state FROM application_automation WHERE application_id = ?",
                String.class, fixture.applicationId())).isEqualTo("NEEDS_ANSWERS");
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM application_automation_history
                WHERE application_id = ?
                  AND previous_state = 'APPROVED_FOR_PREP'
                  AND new_state = 'NEEDS_ANSWERS'
                  AND source = 'SYSTEM'
                """, Integer.class, fixture.applicationId())).isEqualTo(1);
        } finally {
            deleteFixture(fixture);
        }
    }

    private Fixture createFixture() {
        Long jobId = jdbc.queryForObject("""
            INSERT INTO job_opportunities
                (position_title, remote_type, salary_currency, priority, created_at, updated_at)
            VALUES ('PostgreSQL mapping-state fixture', 'REMOTE', 'USD', 3, now(), now())
            RETURNING id
            """, Long.class);
        Long applicationId = jdbc.queryForObject("""
            INSERT INTO applications
                (job_opportunity_id, status, cover_letter_needed, created_at, updated_at)
            VALUES (?, 'SAVED', false, now(), now())
            RETURNING id
            """, Long.class, jobId);
        Long targetId = jdbc.queryForObject("""
            INSERT INTO application_form_targets
                (application_id, normalized_form_url, identity_source, last_confirmed_at,
                 created_at, updated_at)
            VALUES (?, 'https://example.test/jobs/mapping-state', 'USER', now(), now(), now())
            RETURNING id
            """, Long.class, applicationId);
        Long snapshotId = jdbc.queryForObject("""
            INSERT INTO form_observation_snapshots
                (form_target_id, sequence_number, snapshot_fingerprint, observed_at, created_at)
            VALUES (?, 1, repeat('a', 64), now(), now())
            RETURNING id
            """, Long.class, targetId);
        jdbc.update("""
            INSERT INTO observed_questions
                (snapshot_id, external_question_id, question_text, answer_type, required,
                 active, display_order, question_fingerprint, page_key)
            VALUES (?, ?, 'Sanitized required contextual question', 'BOOLEAN', true,
                    true, 0, repeat('b', 64), 'application')
            """, snapshotId, EXTERNAL_QUESTION_ID);
        jdbc.update("""
            INSERT INTO application_automation
                (application_id, state, submission_mode, ats_type, approved_for_prep_at,
                 created_at, updated_at)
            VALUES (?, 'APPROVED_FOR_PREP', 'PREPARE_ONLY', 'UNKNOWN', now(), now(), now())
            """, applicationId);
        return new Fixture(jobId, applicationId, targetId, snapshotId);
    }

    private void deleteFixture(Fixture fixture) {
        jdbc.update("DELETE FROM application_automation_history WHERE application_id = ?",
            fixture.applicationId());
        jdbc.update("DELETE FROM observed_question_mapping_history WHERE mapping_id IN "
            + "(SELECT id FROM observed_question_mappings WHERE form_target_id = ?)", fixture.targetId());
        jdbc.update("DELETE FROM observed_question_mappings WHERE form_target_id = ?", fixture.targetId());
        jdbc.update("DELETE FROM application_automation WHERE application_id = ?", fixture.applicationId());
        jdbc.update("DELETE FROM observed_questions WHERE snapshot_id = ?", fixture.snapshotId());
        jdbc.update("DELETE FROM form_observation_snapshots WHERE id = ?", fixture.snapshotId());
        jdbc.update("DELETE FROM application_form_targets WHERE id = ?", fixture.targetId());
        jdbc.update("DELETE FROM applications WHERE id = ?", fixture.applicationId());
        jdbc.update("DELETE FROM job_opportunities WHERE id = ?", fixture.jobId());
    }

    private record Fixture(Long jobId, Long applicationId, Long targetId, Long snapshotId) {}
}

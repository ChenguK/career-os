package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.chengukargbo.careeros.preparation.PreparationDtos.WorkerFailureRequest;
import com.chengukargbo.careeros.preparation.PreparationEnums.ProviderFailureCode;

@SpringBootTest
@Transactional
class PreparationProviderFailureCodePostgresTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;
    @Autowired private PreparationWorkerService service;

    @Test
    void databaseConstraintIncludesEverySupportedProviderFailureCode() {
        String definition = jdbc.queryForObject("""
            SELECT pg_get_constraintdef(oid)
            FROM pg_constraint
            WHERE conname = 'ck_preparation_event_provider_failure_code'
            """, String.class);

        assertThat(definition).isNotNull();
        for (ProviderFailureCode code : ProviderFailureCode.values()) {
            assertThat(definition).contains(code.name());
        }
    }

    @Test
    void searchableSelectFailuresCommitThroughTheWorkerService() {
        for (ProviderFailureCode code : new ProviderFailureCode[] {
            ProviderFailureCode.ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING,
            ProviderFailureCode.ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS,
            ProviderFailureCode.CUSTOM_VALIDATION_UNSUPPORTED,
            ProviderFailureCode.CUSTOM_REQUIREDNESS_UNRESOLVED,
            ProviderFailureCode.CUSTOM_FIELD_IDENTITY_MISSING,
            ProviderFailureCode.CUSTOM_FIELD_IDENTITY_AMBIGUOUS,
            ProviderFailureCode.CUSTOM_OPTION_IDENTITY_MISSING,
            ProviderFailureCode.CUSTOM_OPTION_IDENTITY_AMBIGUOUS,
            ProviderFailureCode.APPLICATION_FORM_NOT_FOUND,
            ProviderFailureCode.APPLICATION_FORM_AMBIGUOUS
        }) {
            Fixture fixture = fixture(code);

            service.failed(fixture.applicationId(), fixture.sessionId(),
                new WorkerFailureRequest("Provider identity could not be verified", true, code));
            entityManager.flush();
            entityManager.clear();

            assertThat(jdbc.queryForObject(
                "SELECT state FROM application_preparation_sessions WHERE id = ?",
                String.class, fixture.sessionId())).isEqualTo("FAILED");
            assertThat(jdbc.queryForMap("""
                SELECT event_type, retryable, safe_user_message, provider_failure_code
                FROM preparation_session_events
                WHERE session_id = ? AND event_type = 'SESSION_FAILED'
                """, fixture.sessionId()))
                .containsEntry("event_type", "SESSION_FAILED")
                .containsEntry("retryable", true)
                .containsEntry("safe_user_message", "Provider identity could not be verified")
                .containsEntry("provider_failure_code", code.name());
        }
    }

    private Fixture fixture(ProviderFailureCode code) {
        Long jobId = jdbc.queryForObject("""
            INSERT INTO job_opportunities
                (position_title, remote_type, salary_currency, priority, created_at, updated_at)
            VALUES (?, 'REMOTE', 'USD', 3, now(), now())
            RETURNING id
            """, Long.class, "Provider failure fixture " + code.name());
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
            VALUES (?, 'https://example.test/provider-failure', 'USER', now(), now(), now())
            RETURNING id
            """, Long.class, applicationId);
        Long sessionId = jdbc.queryForObject("""
            INSERT INTO application_preparation_sessions
                (application_id, form_target_id, state, started_at, last_progress_at,
                 created_at, updated_at)
            VALUES (?, ?, 'COLLECTING_QUESTIONS', now(), now(), now(), now())
            RETURNING id
            """, Long.class, applicationId, targetId);
        return new Fixture(applicationId, sessionId);
    }

    private record Fixture(Long applicationId, Long sessionId) {}
}

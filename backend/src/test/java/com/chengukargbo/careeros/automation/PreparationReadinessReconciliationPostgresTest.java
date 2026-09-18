package com.chengukargbo.careeros.automation;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.dto.ApplicationRequest;

@SpringBootTest
class PreparationReadinessReconciliationPostgresTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ApplicationService applications;

    @Test
    void materialSelectionAndRemovalReconcileAcrossPostgresqlReloadWithOptionalInput() {
        Fixture fixture = fixture();
        try {
            assertThat(state(fixture.applicationId())).isEqualTo("NEEDS_ANSWERS");

            applications.update(fixture.applicationId(), request(fixture, fixture.materialId()));
            assertThat(state(fixture.applicationId())).isEqualTo("APPROVED_FOR_PREP");

            applications.update(fixture.applicationId(), request(fixture, null));
            // Removing an application selection does not remove a user-controlled
            // active Profile default. Never modify the real Profile to shape a fixture.
            boolean hasDefault=Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM applicant_profiles p JOIN career_materials m ON m.id=p.default_resume_material_id WHERE p.profile_key='PRIMARY' AND m.active)",Boolean.class));
            assertThat(state(fixture.applicationId())).isEqualTo(hasDefault?"APPROVED_FOR_PREP":"NEEDS_ANSWERS");
        } finally {
            cleanup(fixture);
        }
    }

    private String state(Long applicationId) {
        return jdbc.queryForObject(
            "SELECT state FROM application_automation WHERE application_id = ?",
            String.class, applicationId
        );
    }

    private ApplicationRequest request(Fixture value, Long materialId) {
        return new ApplicationRequest(value.jobId(), ApplicationStatus.SAVED, null,
            materialId, false, null, null, null, null, null, null, null, null,
            null, null, null, null, null, null, null);
    }

    private Fixture fixture() {
        Long profileId = jdbc.queryForObject(
            "SELECT id FROM applicant_profiles WHERE profile_key = 'PRIMARY'",
            Long.class
        );
        Long materialId = jdbc.queryForObject("""
            INSERT INTO career_materials
                (applicant_profile_id, material_type, display_name, original_filename,
                 storage_key, mime_type, file_size, active, created_at, updated_at,
                 content_sha256)
            VALUES (?, 'RESUME', 'Reconciliation fixture', 'fixture.pdf',
                    'reconciliation-fixture', 'application/pdf', 1, true, now(), now(),
                    repeat('a', 64))
            RETURNING id
            """, Long.class, profileId);
        Long jobId = jdbc.queryForObject("""
            INSERT INTO job_opportunities
                (position_title, remote_type, salary_currency, priority, created_at, updated_at)
            VALUES ('Reconciliation fixture', 'REMOTE', 'USD', 3, now(), now())
            RETURNING id
            """, Long.class);
        Long applicationId = jdbc.queryForObject("""
            INSERT INTO applications
                (job_opportunity_id, status, cover_letter_needed, created_at, updated_at)
            VALUES (?, 'SAVED', false, now(), now()) RETURNING id
            """, Long.class, jobId);
        jdbc.update("""
            INSERT INTO application_automation
                (application_id, state, submission_mode, ats_type, created_at, updated_at)
            VALUES (?, 'NEEDS_ANSWERS', 'PREPARE_ONLY', 'UNKNOWN', now(), now())
            """, applicationId);
        jdbc.update("""
            INSERT INTO application_locks
                (application_id, lock_state, changed_at, reason, created_at, updated_at)
            VALUES (?, 'NOT_SUBMITTED', now(), 'fixture', now(), now())
            """, applicationId);
        Long targetId = jdbc.queryForObject("""
            INSERT INTO application_form_targets
                (application_id, normalized_form_url, identity_source, last_confirmed_at,
                 created_at, updated_at)
            VALUES (?, 'https://example.test/reconciliation', 'USER', now(), now(), now())
            RETURNING id
            """, Long.class, applicationId);
        Long sessionId = jdbc.queryForObject("""
            INSERT INTO application_preparation_sessions
                (application_id, form_target_id, state, started_at, last_progress_at,
                 created_at, updated_at)
            VALUES (?, ?, 'WAITING_FOR_USER', now(), now(), now(), now()) RETURNING id
            """, Long.class, applicationId, targetId);
        Long snapshotId = jdbc.queryForObject("""
            INSERT INTO form_observation_snapshots
                (form_target_id, preparation_session_id, sequence_number,
                 snapshot_fingerprint, observed_at, created_at)
            VALUES (?, ?, 1, repeat('b', 64), now(), now()) RETURNING id
            """, Long.class, targetId, sessionId);
        jdbc.update("""
            INSERT INTO observed_material_requirements
                (snapshot_id, external_field_id, material_type, field_label, required,
                 display_order, page_key)
            VALUES (?, '_systemfield_resume', 'RESUME', 'Resume', true, 0, 'application')
            """, snapshotId);
        jdbc.update("""
            INSERT INTO observed_questions
                (snapshot_id, external_question_id, question_text, answer_type, required,
                 active, display_order, question_fingerprint, page_key)
            VALUES (?, 'optional_fixture', 'Optional fixture', 'TEXT', false, true, 1,
                    repeat('c', 64), 'application')
            """, snapshotId);
        return new Fixture(profileId, materialId, jobId, applicationId, targetId, sessionId, snapshotId);
    }

    private void cleanup(Fixture value) {
        jdbc.update("DELETE FROM application_automation_history WHERE application_id = ?", value.applicationId());
        jdbc.update("DELETE FROM application_status_history WHERE application_id = ?", value.applicationId());
        jdbc.update("DELETE FROM observed_questions WHERE snapshot_id = ?", value.snapshotId());
        jdbc.update("DELETE FROM observed_material_requirements WHERE snapshot_id = ?", value.snapshotId());
        jdbc.update("DELETE FROM form_observation_snapshots WHERE id = ?", value.snapshotId());
        jdbc.update("DELETE FROM application_preparation_sessions WHERE id = ?", value.sessionId());
        jdbc.update("DELETE FROM application_form_targets WHERE id = ?", value.targetId());
        jdbc.update("DELETE FROM application_locks WHERE application_id = ?", value.applicationId());
        jdbc.update("DELETE FROM application_automation WHERE application_id = ?", value.applicationId());
        jdbc.update("DELETE FROM applications WHERE id = ?", value.applicationId());
        jdbc.update("DELETE FROM job_opportunities WHERE id = ?", value.jobId());
        jdbc.update("DELETE FROM career_materials WHERE id = ?", value.materialId());
    }

    private record Fixture(Long profileId, Long materialId, Long jobId,
        Long applicationId, Long targetId, Long sessionId, Long snapshotId) {}
}

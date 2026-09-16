package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import static com.chengukargbo.careeros.preparation.ObservationDtos.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.ObservationDtos.OptionInput;
import com.chengukargbo.careeros.preparation.ObservationDtos.QuestionInput;
import com.chengukargbo.careeros.preparation.ObservationDtos.SnapshotInput;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

@SpringBootTest
@Transactional
class ObservedOptionIdentityPostgresTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private FormObservationService observations;
    @Test
    void customRequirednessPersistsAtomicallyAndUnknownDoesNotCreateSnapshot() {
        Long applicationId=applicationFixture();
        var q=new QuestionInput("provider:field","Sanitized field",AnswerType.TEXT,true,0,List.of());
        var metadata=new CustomObservationContract("fixture-v1","provider:form",List.of(new ContractControl("provider:field",Requiredness.REQUIRED,null,null,null)),List.of(),true,"provider:submit",0);
        var snapshot=observations.reconcile(applicationId,new SnapshotInput(null,List.of(q),List.of(),metadata));
        assertThat(jdbc.queryForObject("select custom_contract_json from form_observation_snapshots where id=?",String.class,snapshot.id())).contains("REQUIRED").doesNotContain("Sanitized field");
        var unknown=new CustomObservationContract("fixture-v1","provider:form",List.of(new ContractControl("provider:field",Requiredness.UNKNOWN,null,null,null)),List.of(),true,"provider:submit",0);
        assertThatThrownBy(()->observations.reconcile(applicationId,new SnapshotInput(null,List.of(q),List.of(),unknown))).hasMessageContaining("unresolved");
        assertThat(jdbc.queryForObject("select count(*) from form_observation_snapshots s join application_form_targets t on t.id=s.form_target_id where t.application_id=?",Integer.class,applicationId)).isEqualTo(1);
    }

    @Test
    void persistsRepeatedProviderValuesByStableOptionIdentity() {
        Long applicationId = applicationFixture();

        var snapshot = observations.reconcile(applicationId, new SnapshotInput(null, List.of(
            question("checkboxes", AnswerType.MULTI_SELECT, 0,
                option("checkbox-a", "on", 0), option("checkbox-b", "on", 1)),
            question("radios", AnswerType.SINGLE_SELECT, 1,
                option("radio-a", "on", 0), option("radio-b", "on", 1)),
            question("another-question", AnswerType.SINGLE_SELECT, 2,
                option("another-a", "true", 0), option("another-b", "true", 1))
        )));

        assertThat(jdbc.queryForList("""
            SELECT external_option_id, option_value
            FROM observed_options
            WHERE observed_question_id IN (
                SELECT id FROM observed_questions WHERE snapshot_id = ?
            )
            ORDER BY external_option_id
            """, snapshot.id()))
            .hasSize(6)
            .extracting(row -> List.of(row.get("external_option_id"), row.get("option_value")))
            .contains(List.of("checkbox-a", "on"), List.of("checkbox-b", "on"),
                List.of("radio-a", "on"), List.of("radio-b", "on"),
                List.of("another-a", "true"), List.of("another-b", "true"));
    }

    @Test
    void duplicateOrMissingStableIdentityFailsBeforeAnySnapshotPersists() {
        Long applicationId = applicationFixture();
        SnapshotInput duplicate = new SnapshotInput(null, List.of(
            question("checkboxes", AnswerType.MULTI_SELECT, 0,
                option("same", "on", 0), option("same", "true", 1))));
        SnapshotInput missing = new SnapshotInput(null, List.of(
            question("radios", AnswerType.SINGLE_SELECT, 0,
                new OptionInput(null, "on", "Sanitized option", 0))));

        assertThatThrownBy(() -> observations.reconcile(applicationId, duplicate))
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("Duplicate external option ID");
        assertThatThrownBy(() -> observations.reconcile(applicationId, missing))
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("External option ID is required");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM form_observation_snapshots snapshot
            JOIN application_form_targets target ON target.id = snapshot.form_target_id
            WHERE target.application_id = ?
            """, Integer.class, applicationId)).isZero();
    }

    @Test
    void postgresRejectsDuplicateStableIdentityButAllowsDuplicateProviderValue() {
        Long applicationId = applicationFixture();
        Long targetId = jdbc.queryForObject(
            "SELECT id FROM application_form_targets WHERE application_id = ?",
            Long.class, applicationId);
        Long snapshotId = jdbc.queryForObject("""
            INSERT INTO form_observation_snapshots
                (form_target_id, sequence_number, snapshot_fingerprint, observed_at, created_at)
            VALUES (?, 1, repeat('a', 64), now(), now()) RETURNING id
            """, Long.class, targetId);
        Long questionId = jdbc.queryForObject("""
            INSERT INTO observed_questions
                (snapshot_id, external_question_id, question_text, answer_type, required,
                 active, display_order, question_fingerprint, page_key)
            VALUES (?, 'checkboxes', 'Sanitized question', 'MULTI_SELECT', true,
                    true, 0, repeat('b', 64), 'application') RETURNING id
            """, Long.class, snapshotId);
        jdbc.update("""
            INSERT INTO observed_options
                (observed_question_id, external_option_id, option_value, option_label, display_order, active)
            VALUES (?, 'option-a', 'on', 'First', 0, true),
                   (?, 'option-b', 'on', 'Second', 1, true)
            """, questionId, questionId);

        assertThat(jdbc.queryForObject(
            "SELECT count(*) FROM observed_options WHERE observed_question_id = ?",
            Integer.class, questionId)).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO observed_options
                (observed_question_id, external_option_id, option_value, option_label, display_order, active)
            VALUES (?, 'option-a', 'different', 'Duplicate identity', 2, true)
            """, questionId)).hasMessageContaining("uq_observed_options_question_external_id");
    }

    @Test
    void applicationQuestionOptionsUseTheSameStableIdentityContract() {
        Long applicationId = applicationFixture();
        Long questionId = jdbc.queryForObject("""
            INSERT INTO application_questions
                (application_id, external_question_key, canonical_question_key,
                 question_text, answer_type, required, classification, status, source,
                 created_at, updated_at)
            VALUES (?, 'checkboxes', 'checkboxes', 'Sanitized question', 'MULTI_SELECT',
                    true, 'CONTEXTUAL', 'UNANSWERED', 'ATS', now(), now()) RETURNING id
            """, Long.class, applicationId);
        jdbc.update("""
            INSERT INTO application_question_options
                (application_question_id, external_option_id, option_value,
                 option_label, display_order, active)
            VALUES (?, 'option-a', 'on', 'First', 0, true),
                   (?, 'option-b', 'on', 'Second', 1, true)
            """, questionId, questionId);

        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM application_question_options
            WHERE application_question_id = ? AND option_value = 'on'
            """, Integer.class, questionId)).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO application_question_options
                (application_question_id, external_option_id, option_value,
                 option_label, display_order, active)
            VALUES (?, 'option-a', 'different', 'Duplicate identity', 2, true)
            """, questionId)).hasMessageContaining(
                "uq_application_question_options_question_external_id");
    }

    private Long applicationFixture() {
        Long jobId = jdbc.queryForObject("""
            INSERT INTO job_opportunities
                (position_title, remote_type, salary_currency, priority, created_at, updated_at)
            VALUES ('Option identity fixture', 'REMOTE', 'USD', 3, now(), now()) RETURNING id
            """, Long.class);
        Long applicationId = jdbc.queryForObject("""
            INSERT INTO applications
                (job_opportunity_id, status, cover_letter_needed, created_at, updated_at)
            VALUES (?, 'SAVED', false, now(), now()) RETURNING id
            """, Long.class, jobId);
        jdbc.update("""
            INSERT INTO application_form_targets
                (application_id, normalized_form_url, identity_source, last_confirmed_at,
                 created_at, updated_at)
            VALUES (?, 'https://example.test/jobs/options', 'USER', now(), now(), now())
            """, applicationId);
        return applicationId;
    }

    private QuestionInput question(String id, AnswerType type, int order, OptionInput... options) {
        return new QuestionInput(id, "Sanitized question", type, true,
            "application", order, List.of(options));
    }

    private OptionInput option(String id, String value, int order) {
        return new OptionInput(id, value, "Sanitized option", order);
    }
}

package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
@SpringBootTest @Transactional
class ApplicantConstraintPostgresTest {
 @Autowired PreparationAuthorityService authority;@Autowired JdbcTemplate jdbc;@Autowired jakarta.persistence.EntityManager entities;
 @Test void explicitAppConstraintReusesTaskJournalAndOverrideGrantsNoExecutionAuthority(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).isEqualTo("career_os_dry_run_continuation_repair");
  Long app=jdbc.queryForObject("select min(id) from applications where id not in (7,9354)",Long.class);
  Long other=jdbc.queryForObject("select max(id) from applications where id<>?",Long.class,app);
  long authorizations=jdbc.queryForObject("select count(*) from application_execution_operations",Long.class);
  assertThat(authority.constraint(app).blocked()).isFalse();
  authority.confirmRemoteConstraint(app);authority.confirmRemoteConstraint(app);
  assertThat(authority.constraint(app).blocked()).isTrue();
  assertThatThrownBy(()->authority.requireEligible(app)).hasMessageContaining("remote-only");
  assertThat(authority.constraint(other).blocked()).isFalse();
  assertThat(jdbc.queryForObject("select count(*) from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and event_type='APPLICANT_CONSTRAINT_DECISION'",Long.class,app)).isEqualTo(1);
  assertThat(authority.decideConstraint(app,"OVERRIDE_THIS_APPLICATION").blocked()).isFalse();
  assertThat(jdbc.queryForObject("select count(*) from application_execution_operations",Long.class)).isEqualTo(authorizations);
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_COVER_LETTER_WRITING' and state<>'RESOLVED'",Long.class,app)).isEqualTo(1);
 }
 @Test void explicitSkipArchivesWithoutDeletingTheApplicationOrGrantingAuthority(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).isEqualTo("career_os_dry_run_continuation_repair");
  Long app=jdbc.queryForObject("select min(id) from applications where id not in (7,9354)",Long.class);
  long operations=jdbc.queryForObject("select count(*) from application_execution_operations",Long.class);
  authority.confirmRemoteConstraint(app);authority.decideConstraint(app,"SKIP");entities.flush();
  assertThat(jdbc.queryForObject("select lock_state from application_locks where application_id=?",String.class,app)).isEqualTo("ARCHIVED");
  assertThat(jdbc.queryForObject("select count(*) from applications where id=?",Long.class,app)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select count(*) from application_execution_operations",Long.class)).isEqualTo(operations);
  assertThatThrownBy(()->authority.requireEligible(app)).hasMessageContaining("archived");
 }
}

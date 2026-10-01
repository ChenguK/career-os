package com.chengukargbo.careeros.generation;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.EntityManager;
import com.chengukargbo.careeros.applications.ApplicationRepository;

@SpringBootTest @Transactional
class JobContextAcquisitionDetachedPostgresTest {
 @Autowired JdbcTemplate jdbc;@Autowired ApplicationRepository applications;@Autowired EntityManager entities;
 @Test void postingIdentityIsAvailableAfterTheRepositoryTransactionEnds(){
  String url="https://jobs.ashbyhq.com/fixture/11111111-1111-4111-8111-111111111111";
  Long job=jdbc.queryForObject("insert into job_opportunities(position_title,application_url,remote_type,salary_currency,priority,created_at,updated_at) values('Context retrieval fixture',?,'REMOTE','USD',3,now(),now()) returning id",Long.class,url);
  Long app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);
  var loaded=applications.findWithJobOpportunityById(app).orElseThrow();entities.clear();
  assertThat(loaded.getJobOpportunity().getApplicationUrl()).isEqualTo(url);
  assertThat(loaded.getJobOpportunity().getPositionTitle()).isEqualTo("Context retrieval fixture");
 }
}

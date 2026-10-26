package com.chengukargbo.careeros.writing;
import static org.assertj.core.api.Assertions.*;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
@SpringBootTest
class WritingWorkspaceOpenPostgresTest {
 @Autowired WritingWorkspaceService workspaces;@Autowired JdbcTemplate jdbc;
 @MockitoBean com.chengukargbo.careeros.humanreview.SourceReferenceService sources;
 @Test void simultaneousWorkspaceOpenCreatesOneWorkspaceAndOneTemplate()throws Exception{
  assertThat(jdbc.queryForObject("select current_database()",String.class)).isEqualTo("career_os_dry_run_continuation_repair");
  String requirement="FIXTURE_CONCURRENT_"+UUID.randomUUID();
  Long app=jdbc.queryForObject("select min(id) from applications where id<>9354",Long.class);
  Long task=jdbc.queryForObject("insert into application_human_review_tasks(application_id,category,compact_status,explanation,state,external_control_id,created_at,updated_at) values(?,'VERIFY_REQUIRED_MATERIAL','REVIEW','Cover letter','PENDING',?,now(),now()) returning id",Long.class,app,requirement);
  try(var threads=Executors.newFixedThreadPool(2)){
   var ready=new CountDownLatch(2);var start=new CountDownLatch(1);
   Callable<WritingWorkspaceService.Workspace> open=()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Fixture start timed out");return workspaces.open(app,task);};
   var first=threads.submit(open);var second=threads.submit(open);assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();start.countDown();
   var a=first.get(30,TimeUnit.SECONDS);var b=second.get(30,TimeUnit.SECONDS);
   assertThat(a.id()).isEqualTo(b.id());assertThat(a.revisionId()).isEqualTo(b.revisionId());assertThat(a.source().kind()).isEqualTo("SYSTEM_TEMPLATE");
   assertThat(jdbc.queryForObject("select count(*) from writing_contents where application_id=? and requirement_id=?",Long.class,app,requirement)).isEqualTo(1);
   assertThat(jdbc.queryForObject("select count(*) from writing_revisions where writing_content_id=?",Long.class,a.id())).isEqualTo(1);
  }finally{jdbc.update("delete from writing_contents where application_id=? and requirement_id=?",app,requirement);jdbc.update("delete from application_human_review_tasks where id=?",task);}
 }
}

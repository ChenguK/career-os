package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import java.nio.file.*;import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.transaction.TestTransaction;
import com.chengukargbo.careeros.reconciliation.HistoricalReconciliationService;

/** Real HTTP evidence intake against a disposable database; never employer contact. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class RecoveryEvidenceBrowserPostgresTest extends ProviderUploadOperationPostgresTest {
 @LocalServerPort int port;@Autowired HistoricalReconciliationService reconciliation;
 String reviewMode(){return "unavailable";}
 @Test void recoveryBrowserPersistsUnverifiedEvidenceWithoutAuthority()throws Exception{
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  Long company=jdbc.queryForObject("insert into companies(name) values(?) returning id",Long.class,"Synthetic recovery 176 "+UUID.randomUUID());jdbc.update("update job_opportunities set company_id=? where id=(select job_opportunity_id from applications where id=?)",company,app);entities.clear();
  UUID op=UUID.randomUUID();jdbc.update("insert into provider_upload_operations(id,application_id,preparation_approval_id,scope_hash,scope_json,state,expires_at,safe_message) values(?,?,?,repeat('c',64),?,'INDETERMINATE',now()-interval '1 day','Uncertain')",op,app,approval,"{\"provider\":\"FIXTURE\",\"destinationUrl\":\"https://fixture.invalid/job\",\"employer\":\"Fixture\"}");
  String original=jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,op);
  TestTransaction.flagForCommit();TestTransaction.end();
  var root=Path.of(System.getProperty("user.dir")).toAbsolutePath();if(root.endsWith("backend"))root=root.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/workflow-dry-run-e2e.mjs").toString(),Integer.toString(port),app.toString(),reviewMode(),op.toString()).directory(root.toFile()).inheritIO().start();
  try{assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();assertThat(process.exitValue()).isZero();assertThat(jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,op)).isEqualTo(original);assertThat(reconciliation.view(app,op).events()).hasSize(1);assertThat(reconciliation.view(app,op).outcome()).isEqualTo("UNRESOLVED");assertThat(jdbc.queryForObject("select state from provider_upload_operations where id=?",String.class,op)).isEqualTo("INDETERMINATE");assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Integer.class,app)).isZero();}
  finally{process.destroyForcibly();if(!TestTransaction.isActive())TestTransaction.start();}
 }
}

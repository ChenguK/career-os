package com.chengukargbo.careeros.humanreview;
import static org.assertj.core.api.Assertions.*;
import java.util.*;import java.security.*;import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.jobs.intake.*;
import com.chengukargbo.careeros.jobs.*;
import com.chengukargbo.careeros.jobs.dto.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT) @Transactional
class JobIntakeSessionPostgresTest {
 @org.springframework.boot.test.web.server.LocalServerPort int port;
 @org.springframework.test.context.bean.override.mockito.MockitoBean BrowserJobReader reader;
 @Autowired JobIntakeSessionService service;@Autowired SupervisedBrowserSessionRepository repository;@Autowired JdbcTemplate jdbc;
 String id,source,token="a".repeat(64);long apps;
 @BeforeEach void fixture()throws Exception{assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");apps=jdbc.queryForObject("select count(*) from applications",Long.class);source="https://fixture.example/job/"+UUID.randomUUID();String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));id=repository.saveAndFlush(SupervisedBrowserSession.intake(source,hash)).getOpaqueId();}
 BrowserJobReader.Observation observation(String state,String company){return new BrowserJobReader.Observation(state,source,source,"Fixture Writer",company,"Verified visible description. ".repeat(8),"Remote","BROWSER_VISIBLE",company==null?List.of("Employer"):List.of());}
 @Test void connectedHeadedIntakeUsesTheActualWorkerControllerAndOneCanonicalSave()throws Exception{
  service.command(id,"CANCEL");
  var root=java.nio.file.Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();var metadata=java.nio.file.Files.createTempFile("careeros-207-intake-",".json");java.nio.file.Files.delete(metadata);
  org.mockito.Mockito.when(reader.launch(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString())).thenAnswer(call->new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/job-intake-fixture-worker.mjs").toString(),Integer.toString(port),call.getArgument(0),call.getArgument(1),metadata.toString()).directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start());
  org.springframework.test.context.transaction.TestTransaction.flagForCommit();org.springframework.test.context.transaction.TestTransaction.end();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/job-intake-journey.mjs").toString(),Integer.toString(port),source,metadata.toString()).directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try{assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();String output=new String(process.getInputStream().readAllBytes(),StandardCharsets.UTF_8);assertThat(process.exitValue()).as(output).isZero();assertThat(output).contains("VERIFIED_INTAKE_CONTROLLER_HAND_BACK_ONE_APPROVAL_TRACKER");assertThat(jdbc.queryForObject("select count(*) from applications",Long.class)).isEqualTo(apps+1);assertThat(jdbc.queryForObject("select count(*) from application_execution_operations",Integer.class)).isZero();}
  finally{process.destroyForcibly();java.nio.file.Files.deleteIfExists(metadata);org.springframework.test.context.transaction.TestTransaction.start();}
 }
 @Test void anObservedAccessRestrictionRemainsAvailableForOwnedReadOnlyAssistance(){
  var status=service.observation(id,token,new BrowserJobReader.Observation("PAGE_INACCESSIBLE",source,source,null,null,null,null,"BROWSER_VISIBLE",List.of(),Map.of("category","HTTP_ERROR","httpStatus",403,"blockedRequestCount",1,"lastBlockedReason","READ_ONLY_POLICY","lastBlockedResource","FETCH","lastBlockedMethod","POST","token","must-not-be-stored")));
  assertThat(status.active()).isTrue();assertThat(status.result().diagnostic()).containsEntry("blockedRequestCount",1).containsEntry("lastBlockedReason","READ_ONLY_POLICY").doesNotContainKey("token");assertThat(status.result().preview()).isEmpty();assertThat(status.result().job()).isNull();
  assertThat(jdbc.queryForObject("select count(*) from applications",Long.class)).isEqualTo(apps);
 }
 @Test void noFakeApplicationAndNoAuthorityDuringIntake(){assertThat(service.get(id).url()).isEqualTo(source);assertThat(jdbc.queryForObject("select count(*) from applications",Long.class)).isEqualTo(apps);for(String table:List.of("application_execution_operations","submission_authorizations","material_upload_authorizations"))assertThat(jdbc.queryForObject("select count(*) from "+table+" where application_id is null",Long.class)).isZero();}
 @Test void workerOwnershipAndControllerPresenceAreIndependentAndRequired(){assertThatThrownBy(()->service.claim(id,token)).hasMessageContaining("ready companion");assertThatThrownBy(()->service.observation(id,"b".repeat(64),observation("VERIFICATION_REQUIRED",null))).hasMessageContaining("does not own");assertThatThrownBy(()->service.command(id,"HAND_BACK")).hasMessageContaining("companion");}
 @Test void readinessClaimIsSingleUseAndHandbackUsesSameSession(){service.observation(id,token,observation("VERIFICATION_REQUIRED",null));service.presence(id);assertThat(service.claim(id,token).launchClaimed()).isTrue();assertThatThrownBy(()->service.claim(id,token)).hasMessageContaining("unused launch");service.visible(id,token);var command=service.command(id,"HAND_BACK");assertThat(service.acknowledge(id,token,command.commandVersion()).sessionId()).isEqualTo(id);var done=service.observation(id,token,observation("INFORMATION_INCOMPLETE",null));assertThat(done.active()).isFalse();assertThat(done.result().preview()).containsEntry("Job title","Fixture Writer");assertThat(jdbc.queryForObject("select count(*) from applications",Long.class)).isEqualTo(apps);}
 @Test void oneApprovalPersistsCanonicalRecordsAndDuplicateSaveIsIdempotent(){service.observation(id,token,observation("INFORMATION_INCOMPLETE",null));var input=new JobOpportunityRequest(null,"Applicant-corrected title","Documentation","United States",RemoteType.REMOTE,"Full time",null,null,null,null,source,"User source",null,null,(short)2,null,"Verified visible description. ".repeat(8),"Applicant note");var approval=new JobUrlIntakeService.Approval("Synthetic 207 "+id,input,true);var saved=service.approve(id,approval);assertThat(saved.result().job().positionTitle()).isEqualTo("Applicant-corrected title");assertThat(saved.result().job().notes()).isEqualTo("Applicant note");assertThat(saved.result().job().source()).isEqualTo("Applicant-reviewed URL intake");assertThat(saved.result().preview()).containsEntry("Job title","Fixture Writer");var duplicate=service.approve(id,approval);assertThat(duplicate.result().job().id()).isEqualTo(saved.result().job().id());assertThat(jdbc.queryForObject("select count(*) from applications",Long.class)).isEqualTo(apps+1);assertThat(jdbc.queryForObject("select state from application_automation where application_id=?",String.class,saved.result().applicationId())).isEqualTo("NOT_APPROVED");}
 @Test void partialFactsAndDiagnosticSurviveAnIncompleteHandback(){
  service.observation(id,token,new BrowserJobReader.Observation("VERIFICATION_REQUIRED",source,source,"Fixture Writer",null,"Description before verification",null,"BROWSER_VISIBLE",List.of("Employer"),Map.of("category","VERIFICATION_REQUIRED")));
  service.presence(id);service.claim(id,token);service.visible(id,token);
  var result=service.observation(id,token,new BrowserJobReader.Observation("INFORMATION_INCOMPLETE",source,source,null,null,null,null,"BROWSER_VISIBLE",List.of("Employer"))).result();
  assertThat(result.preview()).containsEntry("Job title","Fixture Writer").containsEntry("Description","Description before verification");assertThat(result.diagnostic()).containsEntry("category","VERIFICATION_REQUIRED");
 }
 @Test void repeatedStartResumesAnActiveIntakeWithoutLaunchingAgain(){assertThat(service.start(source).sessionId()).isEqualTo(id);org.mockito.Mockito.verifyNoInteractions(reader);}
 @Test void validApplicationSessionCannotBeBorrowedAsIntake(){assertThatThrownBy(()->service.get(UUID.randomUUID().toString())).hasMessageContaining("not found");assertThatThrownBy(()->service.observation(id,token,new BrowserJobReader.Observation("DISCOVERED","https://foreign.example/job",source,"Other",null,null,null,"BROWSER_VISIBLE",List.of()))).hasMessageContaining("identity changed");}
 @Test void collectionOnlySessionPreservesObservedDraftWithoutAutomaticCanonicalSave(){
  var session=repository.findAll().stream().filter(v->id.equals(v.getOpaqueId())).findFirst().orElseThrow();
  var marker=JobUrlIntakeService.deferred(new JobUrlIntakeService.Result("READING","Reading",null,null,null,source,source,null,List.of(),null));
  session.intakeResult(new tools.jackson.databind.ObjectMapper().writeValueAsString(marker));repository.saveAndFlush(session);
  var result=service.observation(id,token,observation("DISCOVERED","Known employer"));
  assertThat(result.active()).isFalse();assertThat(result.result().state()).isEqualTo("REVIEW_REQUIRED");assertThat(result.result().job()).isNull();assertThat(result.result().preview()).containsEntry("Employer","Known employer");assertThat(result.result().diagnostic()).containsEntry("localSaveDeferred",true);assertThat(jdbc.queryForObject("select count(*) from applications",Long.class)).isEqualTo(apps);
 }
}

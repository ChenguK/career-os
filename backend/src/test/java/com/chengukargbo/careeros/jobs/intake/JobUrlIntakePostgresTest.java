package com.chengukargbo.careeros.jobs.intake;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.net.URI;
import java.util.*;
import java.nio.file.Path;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.generation.*;
import com.chengukargbo.careeros.jobs.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class JobUrlIntakePostgresTest {
 @LocalServerPort int port;@Autowired JobUrlIntakeService intake;@Autowired JdbcTemplate jdbc;
 @Autowired JobOpportunityService jobs;@Autowired com.chengukargbo.careeros.preparation.PreparationAuthorityService authority;
 @MockitoBean PublicPostingHttp http;@MockitoBean BrowserJobReader browser;
 final ObjectMapper json=new ObjectMapper();String board;String id;boolean unavailable,broken;String arrangement="remote";
 @BeforeEach void fixture()throws Exception{
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");board="synthetic193"+UUID.randomUUID().toString().replace("-","");id=UUID.randomUUID().toString();
  when(http.get(any())).thenAnswer(call->{URI u=call.getArgument(0);assertThat(u.toString()).contains(board);if(unavailable)throw new PublicPostingHttp.PostingUnavailable();if(broken)return "not JSON";
   String title="Fixture Engineer",company="Synthetic 193 "+board,description="Responsibilities\nBuild accessible systems and verify published employer requirements.\nRequired qualifications\nVerified fixture engineering experience.\nPreferred qualifications\nOptional compiler knowledge.\nBenefits\nPublished fixture benefits.\nGeographic restrictions\nApplicants must reside in the United States.\nWork authorization\nMust have authorization to work in the United States.";
   if(u.getHost().equals("jobs.lever.co"))return "<title>"+company+" - "+title+"</title>";
   if(u.getHost().equals("jobs.ashbyhq.com"))return "<title>"+title+" @ "+company+"</title>";
   if(u.getHost().equals("api.lever.co"))return json.writeValueAsString(Map.of("id",id,"text",title,"hostedUrl",lever(),"applyUrl",lever()+"/apply","descriptionPlain",description,"workplaceType",arrangement,"categories",Map.of("location","United States","commitment","Full time")));
   if(u.getHost().equals("api.ashbyhq.com"))return json.writeValueAsString(Map.of("jobs",List.of(Map.of("jobUrl",ashby(),"title",title,"descriptionPlain",description,"workplaceType","Hybrid","isRemote",true,"location","New York","employmentType","FullTime"))));
   if(u.getHost().equals("boards-api.greenhouse.io"))return json.writeValueAsString(Map.of("id",193123,"title",title,"company_name",company,"content","<p>"+description.replace("\n","</p><p>")+"</p>","location",Map.of("name","United States")));
   throw new AssertionError("Fixture attempted an unregistered public source");
  });
 }
 String lever(){return "https://jobs.lever.co/"+board+"/"+id;}String ashby(){return "https://jobs.ashbyhq.com/"+board+"/"+id;}String greenhouse(){return "https://job-boards.greenhouse.io/"+board+"/jobs/193123";}
 @Test void threeProvidersPersistCanonicalRecordsAndOfficialEvidenceWithoutAuthority(){for(String url:List.of(lever()+"/apply",ashby()+"/application",greenhouse())){var r=intake.add(url);assertThat(r.state()).isEqualTo("JOB_ADDED");assertThat(r.job().companyName()).startsWith("Synthetic 193 ");assertThat(r.job().salaryMin()).isNull();assertThat(r.job().jobDescription()).contains("Preferred qualifications","United States","Benefits");assertThat(jdbc.queryForObject("select count(*) from job_context_observations where application_id=? and source_url is not null and full_text is not null",Integer.class,r.applicationId())).isEqualTo(1);assertNoExecution(r.applicationId());}assertThat(intake.add(ashby()).job().remoteType()).isEqualTo(RemoteType.HYBRID);}
 @Test void duplicatesPreserveCorrectionsStatusDateAndHistory(){var first=intake.add(lever());var j=first.job();var corrected=jobs.update(j.id(),new com.chengukargbo.careeros.jobs.dto.JobOpportunityRequest(j.companyId(),"Applicant corrected title",null,j.location(),j.remoteType(),j.employmentType(),null,null,null,null,j.applicationUrl(),j.source(),null,null,(short)3,null,"Applicant corrected description",null));jdbc.update("update applications set status='APPLIED',application_date=date '2026-01-02' where id=?",first.applicationId());String before=jdbc.queryForObject("select md5(to_jsonb(a)::text) from applications a where id=?",String.class,first.applicationId());var second=intake.add(lever()+"/apply?utm_source=test");assertThat(second.state()).isEqualTo("EXISTING_JOB_FOUND");assertThat(second.job().id()).isEqualTo(j.id());assertThat(second.job().positionTitle()).isEqualTo(corrected.positionTitle());assertThat(second.job().jobDescription()).isEqualTo("Applicant corrected description");assertThat(jdbc.queryForObject("select md5(to_jsonb(a)::text) from applications a where id=?",String.class,first.applicationId())).isEqualTo(before);assertNoExecution(first.applicationId());}
 @Test void unknownArrangementAndCompensationStayUnknown(){arrangement="unspecified";var r=intake.add(lever());assertThat(r.job().remoteType()).isEqualTo(RemoteType.UNKNOWN);assertThat(r.job().salaryMin()).isNull();assertThat(r.job().salaryMax()).isNull();assertThat(r.missing()).contains("Work arrangement unspecified");assertThat(r.eligibility().blocked()).isFalse();}
 @Test void existingSearchWideRemoteRequirementBlocksOnsiteWithoutGrantingExecution(){var seed=intake.add(lever());authority.confirmRemoteForJobSearch(seed.applicationId());id=UUID.randomUUID().toString();arrangement="on-site";var r=intake.add(lever());assertThat(r.eligibility().blocked()).isTrue();assertThat(r.eligibility().message()).contains("remote");assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_JOB_ELIGIBILITY'",Integer.class,r.applicationId())).isGreaterThan(0);assertNoExecution(r.applicationId());}
 @Test void genericBrowserDiscoverySavesAndReusesCanonicalJobWithoutAuthority(){
  String url="https://www.indeed.com/m/viewjob?jk="+id;
  var observation=new BrowserJobReader.Observation("DISCOVERED",url,url,"Fixture Writer","Synthetic Browser "+board,"Visible verified fixture job description. ".repeat(10),"United States","BROWSER_VISIBLE",List.of());
  var first=intake.completeObservation(url,observation,true);assertThat(first.state()).isEqualTo("JOB_ADDED");assertThat(first.provider()).isEqualTo("GENERIC_HTML");assertThat(first.preview()).containsEntry("Job title","Fixture Writer").containsEntry("Employer","Synthetic Browser "+board);assertThat(first.job().remoteType()).isEqualTo(RemoteType.UNKNOWN);assertNoExecution(first.applicationId());
  var again=intake.completeObservation(url,observation,true);assertThat(again.state()).isEqualTo("EXISTING_JOB_FOUND");assertThat(again.job().id()).isEqualTo(first.job().id());verifyNoInteractions(http);
 }
 @Test void browserVerificationAndMissingIdentityRemainRecoverableWithoutSaving(){
  long before=jdbc.queryForObject("select count(*) from job_opportunities",Long.class);
  var observation=new BrowserJobReader.Observation("VERIFICATION_REQUIRED","https://example.com/job","https://example.com/job",null,null,null,null,"BROWSER_VISIBLE",List.of());
  assertThat(intake.completeObservation("https://example.com/job",observation,true).state()).isEqualTo("VERIFICATION_REQUIRED");assertThat(jdbc.queryForObject("select count(*) from job_opportunities",Long.class)).isEqualTo(before);
 }
 @Test void unsafeUnknownUnavailableAndRetryAreRecoverableWithoutFakeRecords(){long before=jdbc.queryForObject("select count(*) from job_opportunities",Long.class);for(String url:List.of("http://127.0.0.1:8080","https://user:secret@jobs.lever.co/example/123","file:///tmp/a","not-url"))assertThat(intake.add(url).state()).isEqualTo("UNSAFE_URL");assertThat(intake.start("https://example.com/jobs/123")).isInstanceOf(com.chengukargbo.careeros.humanreview.JobIntakeSessionService.Status.class);verifyNoInteractions(http);unavailable=true;assertThat(intake.add(lever()).state()).isEqualTo("POSTING_UNAVAILABLE");unavailable=false;broken=true;assertThat(intake.add(lever()).state()).isEqualTo("INFORMATION_INCOMPLETE");assertThat(jdbc.queryForObject("select count(*) from job_opportunities",Long.class)).isEqualTo(before);broken=false;assertThat(intake.add(lever()).state()).isEqualTo("JOB_ADDED");}
 @Test void headedTrackerIntakeUsesExistingEditorForThreeProviders()throws Exception{
  org.springframework.test.context.transaction.TestTransaction.flagForCommit();org.springframework.test.context.transaction.TestTransaction.end();
  try{
   var root=Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();
   var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/url-intake-journey.mjs").toString(),Integer.toString(port),board,id).directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
   assertThat(process.waitFor(180,java.util.concurrent.TimeUnit.SECONDS)).isTrue();var output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);assertThat(process.exitValue()).as(output).isZero();assertThat(output).contains("VERIFIED_URL_INTAKE_UI","VERIFIED_217_COMPLETE_MISSING_MIXED_DUPLICATE_RESTRICTED_MANUAL");System.out.println(output);var marker=output.lines().filter(line->line.startsWith("VERIFIED_217_CORPUS_SAVED_IDS=")).findFirst().orElseThrow();for(Long app:json.readValue(marker.substring(marker.indexOf('=')+1),Long[].class))assertNoExecution(app);
   var owned=jdbc.queryForList("select a.id from applications a join job_opportunities j on j.id=a.job_opportunity_id join companies c on c.id=j.company_id where c.name=?",Long.class,"Synthetic 193 "+board);assertThat(owned).hasSize(3);owned.forEach(this::assertNoExecution);
  }finally{
   // Only this fixture's exact employer is eligible for cleanup; never delete shared test or user records.
   var owned=jdbc.queryForList("select j.id as job,a.id as app,c.id as company from job_opportunities j join companies c on c.id=j.company_id left join applications a on a.job_opportunity_id=j.id where c.name=?", "Synthetic 193 "+board);
   for(var row:owned){jdbc.update("delete from human_intervention_events where human_review_task_id in(select id from application_human_review_tasks where application_id=?)",row.get("app"));jdbc.update("delete from application_human_review_tasks where application_id=?",row.get("app"));jdbc.update("delete from applications where id=?",row.get("app"));jdbc.update("delete from job_opportunities where id=?",row.get("job"));}jdbc.update("delete from companies where name=?","Synthetic 193 "+board);
  }
 }
 void assertNoExecution(Long app){for(String table:List.of("application_execution_operations","provider_upload_operations","preparation_execution_authorizations","submission_authorizations","application_preparation_sessions","career_materials"))assertThat(jdbc.queryForObject("select count(*) from "+table+" where application_id=?",Integer.class,app)).as(table).isZero();assertThat(jdbc.queryForObject("select state from application_automation where application_id=?",String.class,app)).isEqualTo("NOT_APPROVED");}
 @Test void optionalIntakeFlagsPreserveExistingRequestContracts()throws Exception{
  var request=json.readValue("{\"url\":\"https://fixture.example/job\"}",JobUrlIntakeController.Request.class);assertThat(request.collectOnly()).isNull();
  var payload=json.writeValueAsString(pasted("Applicant supplied details",null));var tree=(tools.jackson.databind.node.ObjectNode)json.readTree(payload);tree.remove("distinctOpportunity");var details=json.treeToValue(tree,JobUrlIntakeService.DetailsRequest.class);assertThat(details.distinctOpportunity()).isNull();assertThat(intake.saveDetails(details).state()).isEqualTo("JOB_ADDED");
 }
 @Test void collectingOfficialDetailsDoesNotSaveBeforeMissingAnswersAreResolved(){
  long before=jdbc.queryForObject("select count(*) from applications",Long.class);var capture=(com.chengukargbo.careeros.humanreview.JobIntakeSessionService.Status)intake.collect(lever());var result=capture.result();
  assertThat(result.state()).isEqualTo("REVIEW_REQUIRED");assertThat(result.preview()).containsKeys("Employer","Job title","Description","Work arrangement");assertThat(result.job()).isNull();assertThat(result.officialPosting()).isNotNull();assertThat(capture.active()).isFalse();assertThat(jdbc.queryForObject("select count(*) from applications",Long.class)).isEqualTo(before);
 }
 JobUrlIntakeService.DetailsRequest pasted(String description,String url){return new JobUrlIntakeService.DetailsRequest("Pasted "+board,new com.chengukargbo.careeros.jobs.dto.JobOpportunityRequest(null,"Technical Writer",null,"United States",RemoteType.UNKNOWN,"Contract",null,null,"USD",null,url,"Applicant-pasted posting",null,null,(short)3,null,description,"Original posting supplied by applicant"));}
 @Test void pastedAndManualDetailsReuseCanonicalSaveWithoutDateOrAuthority(){
  var first=intake.saveDetails(pasted("Original copied responsibilities and qualifications",null));assertThat(first.state()).isEqualTo("JOB_ADDED");assertThat(first.job().source()).isEqualTo("Applicant-pasted posting");assertThat(first.job().salaryMin()).isNull();assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,first.applicationId())).isEqualTo("SAVED");assertThat(jdbc.queryForObject("select application_date from applications where id=?",java.sql.Date.class,first.applicationId())).isNull();assertNoExecution(first.applicationId());
  assertThat(intake.saveDetails(pasted("Original copied responsibilities and qualifications",null)).applicationId()).isEqualTo(first.applicationId());
  assertThat(intake.saveDetails(pasted("Different opportunity with the same employer and title",null)).state()).isEqualTo("AMBIGUOUS_DUPLICATE");
  var distinct=intake.saveDetails(pasted("Different opportunity with the same employer and title","https://fixture.example/distinct/"+board));assertThat(distinct.applicationId()).isNotEqualTo(first.applicationId());assertNoExecution(distinct.applicationId());
 }
 @Test void pastedUrlDuplicateNeverOverwritesAppliedOutcomeOrApplicantCorrections(){
  var request=pasted("Applicant copied source","https://fixture.example/"+board);var first=intake.saveDetails(request);
  jdbc.update("update applications set status='APPLIED',application_date=date '2026-01-02' where id=?",first.applicationId());String before=jdbc.queryForObject("select md5(to_jsonb(a)::text) from applications a where id=?",String.class,first.applicationId());
  var reused=intake.saveDetails(pasted("New copied text must not overwrite the existing application","https://fixture.example/"+board));assertThat(reused.applicationId()).isEqualTo(first.applicationId());assertThat(reused.job().jobDescription()).isEqualTo("Applicant copied source");assertThat(jdbc.queryForObject("select md5(to_jsonb(a)::text) from applications a where id=?",String.class,first.applicationId())).isEqualTo(before);
 }
 @Test void confidentUrlDuplicateReturnsExistingRecordWithoutAnotherInspectionOrQuestion(){var saved=intake.add(lever());clearInvocations(http);var reused=(JobUrlIntakeService.Result)intake.collect(lever()+"/apply?utm_source=test");assertThat(reused.state()).isEqualTo("EXISTING_JOB_FOUND");assertThat(reused.applicationId()).isEqualTo(saved.applicationId());verifyNoInteractions(http);assertNoExecution(saved.applicationId());}
 @Autowired com.chengukargbo.careeros.humanreview.JobIntakeSessionService sessions;
 @Test void capturedOfficialProvenanceSurvivesOneLocalSaveWithoutExecution(){
  var capture=(com.chengukargbo.careeros.humanreview.JobIntakeSessionService.Status)intake.collect(lever());var original=capture.result();var dated=new JobUrlIntakeService.Result(original.state(),original.message(),original.job(),original.applicationId(),original.provider(),original.postingUrl(),original.sourceUrl(),original.observedAt().minusHours(2),original.missing(),original.eligibility(),original.preview(),original.diagnostic(),original.candidates(),original.officialPosting());capture=sessions.collected(lever(),dated);var p=capture.result().officialPosting();var d=p.details();
  var input=new com.chengukargbo.careeros.jobs.dto.JobOpportunityRequest(null,p.title(),null,d.location(),d.arrangement(),d.employmentType(),d.salaryMin(),d.salaryMax(),"USD",d.salaryNotes(),d.applicationUrl(),"Applicant-reviewed URL intake",null,null,(short)3,null,p.text(),null);
  var saved=sessions.approve(capture.sessionId(),new JobUrlIntakeService.Approval(d.company(),input,true)).result();
  assertThat(saved.job().source()).isEqualTo("Official LEVER posting");assertThat(jdbc.queryForObject("select count(*) from job_context_observations where application_id=?",Integer.class,saved.applicationId())).isEqualTo(1);assertThat(sessions.get(capture.sessionId()).result().officialPosting()).isEqualTo(p);var observed=jdbc.queryForObject("select observed_at from job_context_observations where application_id=?",java.time.OffsetDateTime.class,saved.applicationId());assertThat(observed.toInstant()).isCloseTo(dated.observedAt().toInstant(),within(2,java.time.temporal.ChronoUnit.MILLIS));assertNoExecution(saved.applicationId());
 }
 @Test void pastedAndOfficialRequestsShareOneCanonicalUrlClaim()throws Exception {
  org.springframework.test.context.transaction.TestTransaction.flagForCommit();org.springframework.test.context.transaction.TestTransaction.end();
  try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
   var barrier=new java.util.concurrent.CyclicBarrier(2);
   var pasted=executor.submit(()->{barrier.await();return intake.saveDetails(pasted("Applicant-provided description",lever()+"/apply"));});
   var official=executor.submit(()->{barrier.await();return intake.add(lever());});
   var first=pasted.get(20,java.util.concurrent.TimeUnit.SECONDS);var second=official.get(20,java.util.concurrent.TimeUnit.SECONDS);
   assertThat(first.applicationId()).isEqualTo(second.applicationId());assertThat(jdbc.queryForObject("select count(*) from job_opportunities where application_url in (?,?)",Integer.class,lever(),lever()+"/apply")).isEqualTo(1);assertNoExecution(first.applicationId());
  } finally { org.springframework.test.context.transaction.TestTransaction.start(); }
 }
 @Test void oneSidedCompensationAndUnspecifiedCurrencyStayTruthful()throws Exception{
  for(boolean minimum:List.of(true,false)){
   var request=pasted("One-sided compensation from applicant source", "https://fixture.example/"+board+"/"+minimum);var tree=(tools.jackson.databind.node.ObjectNode)json.valueToTree(request);var input=(tools.jackson.databind.node.ObjectNode)tree.get("input");input.put("salaryCurrency","XXX");input.put(minimum?"salaryMin":"salaryMax",85000);input.put("salaryNotes",minimum?"Starting at $85,000":"Up to $85,000");
   var result=intake.saveDetails(json.treeToValue(tree,JobUrlIntakeService.DetailsRequest.class));assertThat(result.job().salaryCurrency()).isEqualTo("XXX");assertThat(minimum?result.job().salaryMin():result.job().salaryMax()).isEqualByComparingTo("85000");assertThat(minimum?result.job().salaryMax():result.job().salaryMin()).isNull();assertNoExecution(result.applicationId());
  }
 }
 @Test void distinctUrlsWithIdenticalTitlesDoNotMerge(){var first=intake.saveDetails(pasted("Same public role title, first opportunity","https://fixture.example/"+board+"/first"));var second=intake.saveDetails(pasted("Same public role title, different opportunity","https://fixture.example/"+board+"/second"));assertThat(second.applicationId()).isNotEqualTo(first.applicationId());assertNoExecution(first.applicationId());assertNoExecution(second.applicationId());}
 @Test void explicitDistinctPostingNeedsNoInventedUrlAndIsIdempotent(){
  var original=intake.saveDetails(pasted("Original opportunity",null));var different=pasted("Different opportunity with a different description",null);
  assertThat(intake.saveDetails(different).state()).isEqualTo("AMBIGUOUS_DUPLICATE");
  var request=new JobUrlIntakeService.DetailsRequest(different.companyName(),different.input(),true);var saved=intake.saveDetails(request);assertThat(saved.applicationId()).isNotEqualTo(original.applicationId());assertThat(saved.job().applicationUrl()).isNull();assertThat(intake.saveDetails(request).applicationId()).isEqualTo(saved.applicationId());assertNoExecution(saved.applicationId());
 }
}

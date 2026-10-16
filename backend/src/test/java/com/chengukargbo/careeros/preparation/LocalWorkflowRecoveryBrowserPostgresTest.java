package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;import java.io.*;import java.nio.file.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.context.transaction.TestTransaction;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;
import static com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(LocalWorkflowRecoveryBrowserPostgresTest.Identity.class)
class LocalWorkflowRecoveryBrowserPostgresTest extends LocalWorkflowRecoveryPostgresTest {
 @LocalServerPort int port;
 @TestConfiguration static class Identity {
  static final java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
  // A trusted authenticated principal is provided ONLY inside this isolated test server.
  @Bean org.springframework.boot.web.servlet.FilterRegistrationBean<jakarta.servlet.Filter> fixtureIdentity(){
   jakarta.servlet.Filter filter=(request,response,chain)->{requests.incrementAndGet();try{chain.doFilter(new jakarta.servlet.http.HttpServletRequestWrapper((jakarta.servlet.http.HttpServletRequest)request){@Override public java.security.Principal getUserPrincipal(){return ()->"synthetic-alice";}},response);}finally{requests.decrementAndGet();}};
   return new org.springframework.boot.web.servlet.FilterRegistrationBean<>(filter);
  }
 }
 @ParameterizedTest @ValueSource(booleans={false,true})
 void localBrowserAnswerToAutomaticRepairAndAuthoritativeNextStep(boolean historical)throws Exception{
  owner();var q=new ObservedQuestion(entities.find(FormObservationSnapshot.class,snapshot),"synthetic-recovery-question","Synthetic recovery question?",AnswerType.BOOLEAN,true,true,1,"b".repeat(64));entities.persist(q);entities.flush();
  var incomplete=new ArrayList<>(plan.items());incomplete.add(new Item(ItemKind.QUESTION,q.getExternalQuestionId(),q.getQuestionText(),true,"BOOLEAN",null,QuestionMappingEnums.MappingState.UNCONFIRMED,"APPLICATION_APPROVED_ANSWER",ItemStatus.NEEDS_ANSWER,true,null,null,null,null,3));when(plans.get(app)).thenReturn(new Response(app,snapshot,plan.snapshotFingerprint(),incomplete,plan.summary()));
  commitFixture();var root=Path.of(System.getProperty("user.dir")).toAbsolutePath();if(root.endsWith("backend"))root=root.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/local-workflow-recovery-e2e.mjs").toString(),Integer.toString(port),app.toString(),Boolean.toString(historical)).directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try(var output=new BufferedReader(new InputStreamReader(process.getInputStream()));var input=new PrintWriter(process.getOutputStream(),true)){
   var line=java.util.concurrent.CompletableFuture.supplyAsync(()->{try{return output.readLine();}catch(IOException e){throw new java.io.UncheckedIOException(e);}}).get(60,java.util.concurrent.TimeUnit.SECONDS);assertThat(line).isEqualTo("APPROVED");
   TestTransaction.start();entities.clear();assertThat(surveyQueue.all(app).getFirst().approvedAnswer()).isEqualTo("false");
   var ready=new ArrayList<>(plan.items());ready.add(new Item(ItemKind.QUESTION,q.getExternalQuestionId(),q.getQuestionText(),true,"BOOLEAN",null,QuestionMappingEnums.MappingState.UNCONFIRMED,"APPLICATION_APPROVED_ANSWER",ItemStatus.READY,false,"false",null,null,null,3));plan=new Response(app,snapshot,plan.snapshotFingerprint(),ready,plan.summary());when(plans.get(app)).thenReturn(plan);approval=approvals.approve(app,new PreparationApprovalDtos.ApproveRequest(approvals.currentPlanHash(app),true)).approvalId();
   if(historical)jdbc.update("insert into provider_upload_operations(id,application_id,preparation_approval_id,scope_hash,scope_json,state,expires_at,safe_message) values(?,?,?,repeat('e',64),'{}','INDETERMINATE',now()-interval '1 day','Uncertain fixture')",UUID.randomUUID(),app,approval);
   defect("{\"planHash\":\"obsolete\"}");String before=intact();TestTransaction.flagForCommit();TestTransaction.end();input.println("DEFECT_READY");
   assertThat(process.waitFor(60,java.util.concurrent.TimeUnit.SECONDS)).isTrue();assertThat(process.exitValue()).isZero();long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);while(Identity.requests.get()!=0&&System.nanoTime()<deadline)Thread.sleep(10);assertThat(Identity.requests.get()).isZero();assertThat(intact()).isEqualTo(before);assertThat(jdbc.queryForObject("select count(*) from local_workflow_recovery_attempts where application_id=? and outcome='VERIFIED'",Integer.class,app)).isEqualTo(1);noAuthority();
  }finally{process.destroyForcibly();if(!TestTransaction.isActive())TestTransaction.start();}
 }
}

package com.chengukargbo.careeros.humanreview;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;
import com.chengukargbo.careeros.preparation.*;
import tools.jackson.databind.ObjectMapper;

class NeedsYouPacketServiceTest {
 private final HumanReviewService reviews=mock(HumanReviewService.class);private final ApplicationPreparationWorkflowService workflow=mock(ApplicationPreparationWorkflowService.class);private final AtsPreparationPlanService plans=mock(AtsPreparationPlanService.class);private final ObservedControlContractService controls=mock(ObservedControlContractService.class);private final QuestionAssistanceService assistance=mock(QuestionAssistanceService.class);private final SourceReferenceService sources=mock(SourceReferenceService.class);private final PreparationApprovalService approvals=mock(PreparationApprovalService.class);
 private final NeedsYouPacketService service=new NeedsYouPacketService(reviews,workflow,plans,controls,assistance,sources,approvals,new ObjectMapper());
 private final String principles="principles",essential="essential";
 @BeforeEach void setup(){
  var requests=List.of(new PreparationWorkflowDtos.HumanRequest(principles,"CUSTOM_WRITTEN_RESPONSE","Which principles resonate?","TEXT",true,"",false),new PreparationWorkflowDtos.HumanRequest(essential,"CONTEXTUAL_DECISION","Can you perform the essential functions?","SINGLE_SELECT",true,"",false));
  when(workflow.get(1L)).thenReturn(new PreparationWorkflowDtos.RunView(1L,"Corporate Tools","Software Engineer",PreparationWorkflowDtos.WorkflowState.WAITING_FOR_USER_INPUT,3,0,0,2,1,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,requests,List.of(),List.of(),new PreparationWorkflowDtos.Advanced(4L,5L,"a".repeat(64),null)));
  when(reviews.details(1L)).thenReturn(List.of(task(10L,principles,"HUMAN_ONLY_NARRATIVE"),task(11L,essential,"APPLICANT_QUESTION"),task(12L,"HUMAN_COVER_LETTER_PDF","LOCAL_MATERIAL")));
  when(controls.current(1L,principles)).thenReturn(new ObservedControlContractService.Control(principles,"Which principles resonate?","TEXT",true,1,List.of()));
  when(controls.current(1L,essential)).thenReturn(new ObservedControlContractService.Control(essential,"Can you perform the essential functions?","SINGLE_SELECT",true,2,List.of(new ObservedControlContractService.Option("yes-id","Yes","Yes",0),new ObservedControlContractService.Option("no-id","No","No",1))));
  when(assistance.get(eq(1L),anyLong())).thenAnswer(call->new QuestionAssistanceService.Packet(call.getArgument(1),"Question",call.<Long>getArgument(1)==10L?QuestionAssistanceService.Mode.HUMAN_ONLY_NO_AI_ASSISTANCE:QuestionAssistanceService.Mode.FULL_AI_ASSISTANCE,null,null,null,List.of(),List.of(),List.of(),null,false));
  when(sources.get(1L,10L)).thenReturn(refs(10L,"COMPANY_PRINCIPLE"));when(sources.get(1L,11L)).thenReturn(refs(11L,"JOB_FUNCTION"));
  var approval=mock(PreparationApprovalDtos.Response.class);when(approval.status()).thenReturn(PreparationApprovalDtos.Status.NONE);when(approvals.status(1L)).thenReturn(approval);
 }
 @Test void reconcilesOnePacketWithExplicitKindsExactOptionsAndLocalMaterial(){var packet=service.reconcile(1L);assertThat(packet.items()).extracting(NeedsYouPacketService.Item::kind).containsExactly("HUMAN_ONLY_NARRATIVE","APPLICANT_QUESTION","LOCAL_MATERIAL");assertThat(packet.items().get(1).options()).extracting(ObservedControlContractService.Option::externalOptionId).containsExactly("yes-id","no-id");verify(reviews).reconcileQueue(1L);}
 @Test void savesExactObservedOptionIdentityAndProviderValue() throws Exception {var plan=mock(AtsPreparationPlanDtos.Response.class);var summary=mock(AtsPreparationPlanDtos.Summary.class);when(plan.summary()).thenReturn(summary);when(summary.automationReady()).thenReturn(false);when(plans.get(1L)).thenReturn(plan);service.submit(1L,new NeedsYouPacketService.Submit(List.of(new NeedsYouPacketService.Answer(11L,essential,null,List.of("yes-id"),false))));var request=ArgumentCaptor.forClass(PreparationWorkflowDtos.SaveResponseRequest.class);verify(workflow).save(eq(1L),request.capture());var stored=new ObjectMapper().readTree(request.getValue().answer());assertThat(stored.path("externalOptionId").asText()).isEqualTo("yes-id");assertThat(stored.path("value").asText()).isEqualTo("Yes");verify(reviews).resolveLocal(1L,11L);}
 @Test void missingEmployerResearchFailsClosed(){when(sources.get(1L,10L)).thenReturn(refs(10L,"RESUME_EMPLOYMENT"));assertThatThrownBy(()->service.reconcile(1L)).hasMessageContaining("Authoritative employer or job support is unavailable");}
 private HumanReviewService.TaskView task(Long id,String external,String kind){return new HumanReviewService.TaskView(id,1L,null,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"QUESTION",external,"PENDING",external,4L,kind);}
 private SourceReferenceService.Packet refs(Long task,String kind){return new SourceReferenceService.Packet(1L,task,"",false,List.of(new SourceReferenceService.Reference(kind,"Source","Fact","https://example.test",null,"b".repeat(64),null,null,null,null)));}
}

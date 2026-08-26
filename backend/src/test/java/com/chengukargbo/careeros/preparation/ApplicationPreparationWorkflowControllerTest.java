package com.chengukargbo.careeros.preparation;

import static org.mockito.ArgumentMatchers.*;import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.List;import org.junit.jupiter.api.Test;import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;import org.springframework.test.context.bean.override.mockito.MockitoBean;import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ApplicationPreparationWorkflowController.class)
class ApplicationPreparationWorkflowControllerTest {
 @Autowired MockMvc mvc;@MockitoBean ApplicationPreparationWorkflowService service;
 private PreparationWorkflowDtos.RunView view(){return new PreparationWorkflowDtos.RunView(7L,"FutureFit","Engineer",PreparationWorkflowDtos.WorkflowState.WAITING_FOR_USER_INPUT,3,1,1,1,1,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,List.of(new PreparationWorkflowDtos.HumanRequest("question-1","CONTEXTUAL_DECISION","Authorized to work?","BOOLEAN",true,"Explicit decision required",false)),List.of(),List.of(),new PreparationWorkflowDtos.Advanced(2L,3L,"a".repeat(64),4L));}
 @Test void readsAndResumesWithoutCreatingAuthorization()throws Exception{when(service.get(7L)).thenReturn(view());when(service.resume(7L)).thenReturn(view());mvc.perform(get("/api/applications/7/preparation/workflow")).andExpect(status().isOk()).andExpect(jsonPath("$.humanRequests[0].question").value("Authorized to work?")).andExpect(jsonPath("$.advanced.snapshotFingerprint").exists());mvc.perform(post("/api/applications/7/preparation/workflow/resume")).andExpect(status().isOk()).andExpect(jsonPath("$.nextAction").value("NONE"));}
 @Test void acceptsOnlyConfirmedBoundedResponseAndSupportsApprovalRevocationAndReview()throws Exception{when(service.save(eq(7L),any())).thenReturn(view());when(service.approve(7L,9L)).thenReturn(view());when(service.revoke(7L,9L)).thenReturn(view());when(service.completeReview(7L)).thenReturn(view());mvc.perform(post("/api/applications/7/preparation/workflow/responses").contentType("application/json").content("{\"requirementId\":\"question-1\",\"answer\":\"Yes\",\"answerScope\":\"APPLICATION_ONLY\",\"userConfirmed\":true}")).andExpect(status().isOk());mvc.perform(post("/api/applications/7/preparation/workflow/responses").contentType("application/json").content("{\"requirementId\":\"invented\",\"answer\":\"Yes\",\"answerScope\":\"APPLICATION_ONLY\",\"userConfirmed\":false}")).andExpect(status().isBadRequest());mvc.perform(post("/api/applications/7/preparation/workflow/responses/9/approve")).andExpect(status().isOk());mvc.perform(post("/api/applications/7/preparation/workflow/responses/9/revoke")).andExpect(status().isOk());mvc.perform(post("/api/applications/7/preparation/workflow/review/complete")).andExpect(status().isOk());}
}

package com.chengukargbo.careeros.preparation;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PreparationApprovalController.class)
class PreparationApprovalControllerTest {
    @Autowired MockMvc mvc; @MockitoBean PreparationApprovalService service;
    @Test void readsAndExplicitlyApprovesCurrentServerPlan() throws Exception {var response=new PreparationApprovalDtos.Response(9L,"1","a".repeat(64),PreparationApprovalDtos.Status.NONE,null,null,null,3L,"b".repeat(64),null,null,null,null,List.of());when(service.status(9L)).thenReturn(response);mvc.perform(get("/api/applications/9/automation/preparation-approval")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NONE"));when(service.approve(eq(9L),any())).thenReturn(response);mvc.perform(post("/api/applications/9/automation/preparation-approval").contentType("application/json").content("{\"planHash\":\""+"a".repeat(64)+"\",\"acknowledged\":true}")).andExpect(status().isOk());verify(service).approve(eq(9L),any());}
    @Test void rejectsMissingAcknowledgement() throws Exception {mvc.perform(post("/api/applications/9/automation/preparation-approval").contentType("application/json").content("{\"planHash\":\""+"a".repeat(64)+"\",\"acknowledged\":false}")).andExpect(status().isBadRequest());verify(service,never()).approve(any(),any());}
}

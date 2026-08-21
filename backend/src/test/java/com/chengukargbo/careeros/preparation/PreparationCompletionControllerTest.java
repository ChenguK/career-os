package com.chengukargbo.careeros.preparation;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PreparationCompletionReadController.class)
class PreparationCompletionControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean PreparationCompletionService service;

    @Test void reportsPreTransitionEligibilityWithoutRequiringCompletion() throws Exception {
        var response=new PreparationCompletionDtos.Eligibility(true,false,null,null,9L,33L,
            28L,27L,15L,3,3,0,0,4,1,false,"PREPARE_ONLY","PREPARING_FIELDS");
        when(service.eligibility(9L,33L)).thenReturn(response);
        mvc.perform(get("/api/applications/9/preparation/sessions/33/completion/eligibility"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.eligible").value(true))
            .andExpect(jsonPath("$.alreadyCompleted").value(false))
            .andExpect(jsonPath("$.plannedCount").value(3))
            .andExpect(jsonPath("$.preparedCount").value(3))
            .andExpect(jsonPath("$.failedCount").value(0))
            .andExpect(jsonPath("$.skippedCount").value(0))
            .andExpect(jsonPath("$.state").value("PREPARING_FIELDS"));
    }
}

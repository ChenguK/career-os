package com.chengukargbo.careeros.preparation;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AtsPreparationPlanController.class)
class AtsPreparationPlanControllerTest {
    @Autowired MockMvc mvc; @MockitoBean AtsPreparationPlanService service;
    @Test void exposesReadOnlyPreparationPlan() throws Exception {
        var summary=new AtsPreparationPlanDtos.Summary(0,0,0,0,0,0,0,true,List.of());
        when(service.get(9L)).thenReturn(new AtsPreparationPlanDtos.Response(9L,7L,"fp",List.of(),summary));
        mvc.perform(get("/api/applications/9/automation/preparation-plan"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.applicationId").value(9))
            .andExpect(jsonPath("$.summary.automationReady").value(true));
    }
}

package com.chengukargbo.careeros.preparation;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.chengukargbo.careeros.preparation.PreparationDtos.*;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;

@WebMvcTest(ApplicationPreparationController.class)
class ApplicationPreparationControllerTest {
    @Autowired private MockMvc mockMvc;
    @MockitoBean private ApplicationPreparationService service;
    @MockitoBean private PreparationExecutionService execution;
    @MockitoBean private PreparationExecutionAttemptService attempts;
    @MockitoBean private LegacyPreparationExecutionReconciliationService legacyReconciliations;
    @MockitoBean private HistoricalPreparationContinuationService historicalContinuation;

    @Test
    void exposesCapabilitySessionActionsAndImmutableEvents() throws Exception {
        Response empty = new Response(PreparationCapability.SESSION_ONLY, null);
        when(service.get(12L)).thenReturn(empty);
        when(service.initialize(12L)).thenReturn(empty);
        when(service.cancel(12L)).thenReturn(empty);
        when(service.retry(12L)).thenReturn(empty);
        String hash="a".repeat(64);
        when(execution.authorize(eq(12L),any())).thenReturn(new PreparationExecutionDtos.Contract(
            12L,7L,4L,8L,9L,1,"1",hash,3L,"b".repeat(64),"https://example.test/form",
            OffsetDateTime.now(),OffsetDateTime.now().plusMinutes(5),
            PreparationExecutionDtos.AuthorizationStatus.CURRENT,0,List.of(),List.of(),List.of(),false,"PREPARE_ONLY"));
        when(execution.begin(eq(12L),eq(8L),any())).thenReturn(new PreparationExecutionDtos.AuthorizationResponse(
            8L,12L,7L,3L,4L,hash,OffsetDateTime.now(),OffsetDateTime.now().plusMinutes(5),
            OffsetDateTime.now(),PreparationExecutionDtos.AuthorizationStatus.CONSUMED,false,false,false,false,"PREPARE_ONLY"));
        when(attempts.evidence(12L,8L)).thenReturn(new PreparationExecutionAttemptDtos.EvidenceResponse(
            8L,true,true,null,PreparationExecutionAttemptDtos.RecoveryEligibility.NOT_RECOVERABLE_LEGACY_UNKNOWN,null));
        when(service.events(12L)).thenReturn(List.of(new Event(
            1L, 5L, EventType.SESSION_INITIALIZED,
            OffsetDateTime.parse("2026-08-18T12:00:00Z"), false,
            "Preparation session initialized", null, null
        )));

        mockMvc.perform(get("/api/applications/12/preparation"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.capability").value("SESSION_ONLY"))
            .andExpect(jsonPath("$.session").doesNotExist());
        mockMvc.perform(post("/api/applications/12/preparation/initialize"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/applications/12/preparation/cancel"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/applications/12/preparation/retry"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/applications/12/preparation/resume")
            .contentType("application/json").content("{\"sessionId\":7,\"preparationApprovalId\":4,\"planHash\":\""+hash+"\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.uploadAuthorized").value(false));
        mockMvc.perform(post("/api/applications/12/preparation/execution-authorizations/8/begin")
            .contentType("application/json").content("{\"sessionId\":7,\"preparationApprovalId\":4,\"planHash\":\""+hash+"\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONSUMED"));
        mockMvc.perform(get("/api/applications/12/preparation/execution-authorizations/8/evidence"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.recoveryEligibility").value("NOT_RECOVERABLE_LEGACY_UNKNOWN"));
        mockMvc.perform(get("/api/applications/12/preparation/events"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].eventType")
                .value("SESSION_INITIALIZED"))
            .andExpect(jsonPath("$[0].safeUserMessage")
                .value("Preparation session initialized"));

        verify(service).initialize(12L);
        verify(service).cancel(12L);
        verify(service).retry(12L);
        verify(execution).authorize(eq(12L),any());
    }
}

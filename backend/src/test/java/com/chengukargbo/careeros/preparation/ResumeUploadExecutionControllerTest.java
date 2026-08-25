package com.chengukargbo.careeros.preparation;

import static org.mockito.ArgumentMatchers.*;import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.OffsetDateTime;import org.junit.jupiter.api.Test;import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ResumeUploadExecutionController.class)
class ResumeUploadExecutionControllerTest {
 @Autowired MockMvc mvc;@MockitoBean ResumeUploadExecutionService service;
 @Test void returnsFrozenSafeContractWithoutStorageIdentity() throws Exception {var now=OffsetDateTime.now();
  when(service.contract(eq(9L),eq(52L),any())).thenReturn(new ResumeUploadExecutionDtos.Contract(9L,33L,52L,40L,
   "a".repeat(64),"ASHBY","https://jobs.ashbyhq.com/acme/job","_systemfield_resume","FILE",1L,"RESUME",100L,
   "application/pdf","resume.pdf","b".repeat(64),now.plusMinutes(5),1,true,false,false,false,"PREPARE_ONLY"));
  mvc.perform(post("/api/applications/9/manual-review/resume-upload-authorizations/52/execution-contract")
   .contentType(MediaType.APPLICATION_JSON).content("{\"sessionId\":33}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.externalId").value("_systemfield_resume"))
   .andExpect(jsonPath("$.maximumUploadInteractions").value(1)).andExpect(jsonPath("$.storageKey").doesNotExist())
   .andExpect(jsonPath("$.sha256").doesNotExist()).andExpect(jsonPath("$.approvedValue").doesNotExist());}
 @Test void deliversBytesOnlyWithHeaderCapability() throws Exception {when(service.bytes(9L,52L,"token"))
   .thenReturn(new ResumeUploadExecutionService.MaterialBytes("safe".getBytes(),"application/pdf","resume.pdf"));
  mvc.perform(get("/api/applications/9/manual-review/resume-upload-authorizations/52/material")
   .header("X-CareerOS-Material-Capability","token")).andExpect(status().isOk())
   .andExpect(header().string("Cache-Control","no-store")).andExpect(content().bytes("safe".getBytes()));}
 @Test void recordsOnlyBoundedResult() throws Exception {when(service.record(eq(9L),eq(52L),any())).thenReturn(
   new ResumeUploadExecutionDtos.ResultResponse(4L,52L,"FAILED_MISSING",0,"Control unavailable",OffsetDateTime.now(),false,true));
  mvc.perform(post("/api/applications/9/manual-review/resume-upload-authorizations/52/result")
   .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"FAILED_MISSING\",\"interactionAttempted\":false,\"safeMessage\":\"Control unavailable\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.interactionCount").value(0))
   .andExpect(jsonPath("$.authorizationRevoked").value(true));}
}

package com.chengukargbo.careeros.reconciliation;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.http.*;

@WebMvcTest(HistoricalReconciliationController.class)
class HistoricalReconciliationControllerTest {
 @Autowired MockMvc mvc;@MockitoBean HistoricalReconciliationService service;
 UUID op=UUID.randomUUID();String base(){return "/api/applications/8/historical-reconciliation/"+op;}
 @Test void localReadIsPrivateAndDoesNotDispatch()throws Exception{when(service.view(8L,op)).thenReturn(new HistoricalReconciliationService.View(op,"INDETERMINATE","submission=false","FIXTURE","https://fixture.invalid/job",List.of(),List.of(),"UNRESOLVED","Obtain evidence","Inquiry",false));mvc.perform(get(base())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.executionPermitted").value(false));verify(service).view(8L,op);verifyNoMoreInteractions(service);}
 @Test void multipartDescriptionUsesSeparateEvidenceIntake()throws Exception{var part=new MockMultipartFile("evidence","","application/json","{\"source\":\"NO_EVIDENCE\",\"proposedOutcome\":\"UNRESOLVED\",\"description\":\"No record available\"}".getBytes());mvc.perform(multipart(base()).file(part)).andExpect(status().isOk());verify(service).intake(eq(8L),eq(op),argThat(v->v.source().equals("NO_EVIDENCE")&&v.proposedOutcome()==HistoricalEvidencePolicy.Outcome.UNRESOLVED),isNull());verifyNoMoreInteractions(service);}
 @Test void reviewerWithoutSeparateCredentialIsRejected()throws Exception{when(service.review(eq(8L),eq(op),any(),isNull())).thenThrow(new org.springframework.web.server.ResponseStatusException(HttpStatus.FORBIDDEN));mvc.perform(post(base()+"/review").contentType(MediaType.APPLICATION_JSON).content("{\"evidenceIds\":[],\"proposedOutcome\":\"CONFIRMED_SUBMITTED\",\"rationale\":\"Applicant request\"}")).andExpect(status().isForbidden());}
}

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
 @Test void authorizedDiagnosticReadIsPrivateAndDoesNotDispatch()throws Exception{when(service.view(8L,op)).thenReturn(new HistoricalReconciliationService.View(op,"INDETERMINATE","submission=false","FIXTURE","https://fixture.invalid/job",List.of(),List.of(),"UNRESOLVED","Obtain evidence","Inquiry",false));mvc.perform(get(base()).header("X-Reconciliation-Reviewer","synthetic-reviewer")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.executionPermitted").value(false));verify(service).authorizeReviewer("synthetic-reviewer");verify(service).view(8L,op);verifyNoMoreInteractions(service);}
 @Test void applicantProjectionExcludesTechnicalAudit()throws Exception{when(service.applicantView(8L,op)).thenReturn(new HistoricalReconciliationService.ApplicantView("UNAVAILABLE","Arrange independent review","Inquiry",List.of(),false));mvc.perform(get(base()+"/applicant")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.reviewStatus").value("UNAVAILABLE")).andExpect(jsonPath("$.timeline").doesNotExist()).andExpect(jsonPath("$.operationId").doesNotExist()).andExpect(jsonPath("$.originalScope").doesNotExist());verify(service).applicantView(8L,op);verifyNoMoreInteractions(service);}
 @Test void diagnosticsRequireSeparateCredential()throws Exception{doThrow(new org.springframework.web.server.ResponseStatusException(HttpStatus.FORBIDDEN)).when(service).authorizeReviewer(null);mvc.perform(get(base())).andExpect(status().isForbidden());verify(service,never()).view(anyLong(),any());}
 @Test void applicantCannotChooseReconciliationOutcome()throws Exception{var part=new MockMultipartFile("evidence","","application/json","{\"source\":\"EMPLOYER_EMAIL\",\"description\":\"Fixture confirmation\"}".getBytes());mvc.perform(multipart(base()+"/applicant").file(part)).andExpect(status().isOk());verify(service).applicantIntake(eq(8L),eq(op),argThat(v->v.source().equals("EMPLOYER_EMAIL")&&v.description().equals("Fixture confirmation")),isNull());verifyNoMoreInteractions(service);}
 @Test void multipartDescriptionUsesSeparateEvidenceIntake()throws Exception{var part=new MockMultipartFile("evidence","","application/json","{\"source\":\"NO_EVIDENCE\",\"proposedOutcome\":\"UNRESOLVED\",\"description\":\"No record available\"}".getBytes());mvc.perform(multipart(base()).file(part)).andExpect(status().isOk());verify(service).authorizeReviewer(null);verify(service).intake(eq(8L),eq(op),argThat(v->v.source().equals("NO_EVIDENCE")&&v.proposedOutcome()==HistoricalEvidencePolicy.Outcome.UNRESOLVED),isNull());verifyNoMoreInteractions(service);}
 @Test void reviewerWithoutSeparateCredentialIsRejected()throws Exception{when(service.review(eq(8L),eq(op),any(),isNull())).thenThrow(new org.springframework.web.server.ResponseStatusException(HttpStatus.FORBIDDEN));mvc.perform(post(base()+"/review").contentType(MediaType.APPLICATION_JSON).content("{\"evidenceIds\":[],\"proposedOutcome\":\"CONFIRMED_SUBMITTED\",\"rationale\":\"Applicant request\"}")).andExpect(status().isForbidden());}
}

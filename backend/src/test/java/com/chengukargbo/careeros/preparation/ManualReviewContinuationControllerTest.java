package com.chengukargbo.careeros.preparation;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.chengukargbo.careeros.preparation.ResumeUploadAuthorizationDtos.*;

@WebMvcTest(ManualReviewContinuationController.class)
class ManualReviewContinuationControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean TextRestorationAuthorizationService restorations;
    @MockitoBean MaterialUploadAuthorizationService uploads;

    @Test void reportsSafeResumeUploadEligibility() throws Exception {
        when(uploads.eligibility(9L)).thenReturn(new Eligibility(true,null,null,9L,33L,
            "READY_FOR_REVIEW",40L,"a".repeat(64),28L,27L,15L,1L,"RESUME",true,
            "ASHBY",true,"_systemfield_resume","FILE",null,null,null,"PREPARE_ONLY"));
        mvc.perform(get("/api/applications/9/manual-review/resume-upload-authorization/eligibility"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.eligible").value(true))
            .andExpect(jsonPath("$.digestVerified").value(true))
            .andExpect(jsonPath("$.providerIdentityAvailable").value(true))
            .andExpect(jsonPath("$.externalId").value("_systemfield_resume"))
            .andExpect(jsonPath("$.expectedControlType").value("FILE"))
            .andExpect(jsonPath("$.materialSha256").doesNotExist())
            .andExpect(jsonPath("$.materialStorageKey").doesNotExist());
    }

    @Test void authorizesWithoutSerializingPrivateMaterialOrApprovedValues() throws Exception {
        OffsetDateTime issued=OffsetDateTime.parse("2026-08-24T12:00:00Z");
        when(uploads.authorize(eq(9L),any())).thenReturn(new AuthorizationResponse(52L,
            "RESUME_UPLOAD_ONLY","CURRENT",9L,33L,40L,"a".repeat(64),28L,3,
            "b".repeat(64),27L,15L,1L,"RESUME",7L,"ASHBY","_systemfield_resume",
            "FILE",1,issued,issued.plusMinutes(10),null,true,false,false,false));
        mvc.perform(post("/api/applications/9/manual-review/resume-upload-authorizations")
            .contentType(MediaType.APPLICATION_JSON).content(request(true)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.authorizationId").value(52))
            .andExpect(jsonPath("$.operation").value("RESUME_UPLOAD_ONLY"))
            .andExpect(jsonPath("$.maximumUploadInteractions").value(1))
            .andExpect(jsonPath("$.uploadAuthorized").value(true))
            .andExpect(jsonPath("$.refillAuthorized").value(false))
            .andExpect(jsonPath("$.contextualAnswerAuthorized").value(false))
            .andExpect(jsonPath("$.submissionAuthorized").value(false))
            .andExpect(jsonPath("$.materialSha256").doesNotExist())
            .andExpect(jsonPath("$.materialStorageKey").doesNotExist())
            .andExpect(jsonPath("$.approvedValue").doesNotExist());
    }

    @Test void explicitAcknowledgementIsRequired() throws Exception {
        mvc.perform(post("/api/applications/9/manual-review/resume-upload-authorizations")
            .contentType(MediaType.APPLICATION_JSON).content(request(false)))
            .andExpect(status().isBadRequest());
    }

    private static String request(boolean acknowledged){return """
        {"sessionId":33,"snapshotId":40,"preparationApprovalId":28,
         "executionAuthorizationId":27,"approvedFieldPlanId":15,"careerMaterialId":1,
         "expectedPlanHash":"%s","acknowledged":%s}
        """.formatted("b".repeat(64),acknowledged);}
}

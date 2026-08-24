package com.chengukargbo.careeros.materials;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.chengukargbo.careeros.materials.CareerMaterial.MaterialType;
import com.chengukargbo.careeros.materials.HistoricalMaterialDigestDtos.*;

@WebMvcTest(CareerMaterialController.class)
class HistoricalMaterialDigestControllerTest {
    @Autowired MockMvc mvc;@MockitoBean CareerMaterialService materials;
    @MockitoBean HistoricalMaterialDigestVerificationService verification;
    private static final OffsetDateTime VERSION=OffsetDateTime.parse("2026-08-20T12:00:00Z");

    @Test void explicitlyVerifiesStoredContentWithoutAcceptingAClientDigest() throws Exception {
        when(verification.verify(eq(8L),any())).thenReturn(new VerifyResponse(8L,MaterialType.RESUME,
            VerificationResult.BACKFILLED,"SHA-256","a".repeat(64),100L,VERSION));
        mvc.perform(post("/api/applicant-profile/materials/8/verify-content-digest")
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"expectedMaterialType":"RESUME","expectedVersionIdentity":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                 "expectedFileSize":100,"expectedUpdatedAt":"2026-08-20T12:00:00Z"}
                """))
            .andExpect(status().isOk()).andExpect(jsonPath("$.result").value("BACKFILLED"))
            .andExpect(jsonPath("$.algorithm").value("SHA-256"))
            .andExpect(jsonPath("$.contentSha256").value("a".repeat(64)))
            .andExpect(jsonPath("$.path").doesNotExist()).andExpect(jsonPath("$.bytes").doesNotExist());
        verify(verification).verify(eq(8L),argThat(request->request.expectedVersionIdentity().equals("a".repeat(64))
            &&request.expectedFileSize()==100L&&request.expectedUpdatedAt().isEqual(VERSION)));
    }

    @Test void rejectsIncompleteExpectedIdentity() throws Exception {
        mvc.perform(post("/api/applicant-profile/materials/8/verify-content-digest")
            .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(verification);
    }

    @Test void exposesOpaqueReadOnlyVersionIdentityWithoutStorageDetails() throws Exception {
        when(verification.status(8L)).thenReturn(new StatusResponse(8L,MaterialType.RESUME,100L,
            VERSION,"b".repeat(64),MaterialContentVerificationService.Status.DIGEST_MISSING));
        mvc.perform(get("/api/applicant-profile/materials/8/content-digest-verification"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DIGEST_MISSING"))
            .andExpect(jsonPath("$.versionIdentity").value("b".repeat(64)))
            .andExpect(jsonPath("$.storageKey").doesNotExist()).andExpect(jsonPath("$.path").doesNotExist());
    }
}

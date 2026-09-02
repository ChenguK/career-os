package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;import static org.mockito.ArgumentMatchers.*;import static org.mockito.Mockito.*;
import java.time.OffsetDateTime;import java.util.*;
import org.junit.jupiter.api.BeforeEach;import org.junit.jupiter.api.Test;import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;import org.mockito.junit.jupiter.MockitoExtension;import org.mockito.junit.jupiter.MockitoSettings;import org.mockito.quality.Strictness;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.*;

@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness=Strictness.LENIENT)
class ResumeUploadExecutionServiceTest {
 @Mock MaterialUploadAuthorizationService authorizations;@Mock MaterialUploadByteCapabilityRepository capabilities;
 @Mock MaterialUploadResultRepository results;@Mock CareerMaterialRepository materials;@Mock CareerMaterialStorage storage;
 @Mock MaterialContentVerificationService verification;@Mock MaterialUploadAuthorization authorization;@Mock CareerMaterial material;
 @Mock MaterialUploadProviderPolicyRegistry providerPolicies;
 @InjectMocks ResumeUploadExecutionService service;OffsetDateTime expiry=OffsetDateTime.now().plusMinutes(10);
 @BeforeEach void setup(){when(authorization.getId()).thenReturn(52L);when(authorization.getApplicationId()).thenReturn(9L);
  when(authorization.getSessionId()).thenReturn(33L);when(authorization.getSnapshotId()).thenReturn(40L);
  when(authorization.getSnapshotFingerprint()).thenReturn("a".repeat(64));when(authorization.getProvider()).thenReturn("ASHBY");
  when(authorization.getFormNormalizedUrl()).thenReturn("https://jobs.ashbyhq.com/acme/job");
  when(authorization.getExternalId()).thenReturn("_systemfield_resume");when(authorization.getExpectedControlType()).thenReturn("FILE");
  when(authorization.getMaterialId()).thenReturn(1L);when(authorization.getMaterialType()).thenReturn("RESUME");
  when(authorization.getMaterialFileSize()).thenReturn(4L);when(authorization.getMaterialMimeType()).thenReturn("application/pdf");
  when(authorization.getMaterialOriginalFilename()).thenReturn("Chengu Kargbo - Software Engineer Resume.pdf");
  when(authorization.getMaterialUpdatedAt()).thenReturn(OffsetDateTime.parse("2026-08-19T01:59:35Z"));
  when(authorization.getMaterialSha256()).thenReturn("c".repeat(64));when(authorization.getMaximumUploadInteractions()).thenReturn(1);
  when(authorization.getOperation()).thenReturn("SINGLE_FILE_UPLOAD");when(providerPolicies.require("ASHBY")).thenReturn(mock(MaterialUploadProviderPolicy.class));
  when(authorization.getExpiresAt()).thenReturn(expiry);when(authorizations.requireExecution(9L,33L,52L)).thenReturn(authorization);
  when(materials.findById(1L)).thenReturn(Optional.of(material));when(material.isActive()).thenReturn(true);
  when(material.getMaterialType()).thenReturn(CareerMaterial.MaterialType.RESUME);when(material.getFileSize()).thenReturn(4L);
  when(material.getOriginalFilename()).thenReturn("Chengu Kargbo - Software Engineer Resume.pdf");
  when(material.getUpdatedAt()).thenReturn(OffsetDateTime.parse("2026-08-19T01:59:35Z"));when(material.getContentSha256()).thenReturn("c".repeat(64));
  when(material.getStorageKey()).thenReturn("safe-key");when(verification.verify(any())).thenReturn(new MaterialContentVerificationService.Result(MaterialContentVerificationService.Status.VERIFIED));}

 @Test void issuesSafeShortLivedContractWithoutPathOrDigest(){var value=service.contract(9L,52L,new ResumeUploadExecutionDtos.ContractRequest(33L));
  assertThat(value.externalId()).isEqualTo("_systemfield_resume");assertThat(value.maximumUploadInteractions()).isEqualTo(1);
  assertThat(value.materialFilename()).isEqualTo("Chengu Kargbo - Software Engineer Resume.pdf");
  assertThat(value.toString()).doesNotContain("safe-key").doesNotContain("c".repeat(64));verify(capabilities).saveAndFlush(any());}
 @Test void refusalOccursBeforeCapabilityIssuance(){when(authorizations.requireExecution(9L,33L,52L)).thenThrow(new BusinessValidationException("expired"));
  assertThatThrownBy(()->service.contract(9L,52L,new ResumeUploadExecutionDtos.ContractRequest(33L))).hasMessage("expired");
  verifyNoInteractions(capabilities,storage);}
 @Test void wrongOrUsedByteCapabilityFailsBeforeStorage(){when(capabilities.findForFetch(anyString())).thenReturn(Optional.empty());
  assertThatThrownBy(()->service.bytes(9L,52L,"wrong")).hasMessageContaining("invalid");verifyNoInteractions(storage);}
 @Test void beginConsumesBeforeTheWorkerInteraction(){service.beginInteraction(9L,52L,new ResumeUploadExecutionDtos.ContractRequest(33L));
  verify(authorizations).consume(52L);verifyNoInteractions(storage);}
 @Test void providerFailureAfterAttemptRequiresPriorConsumption(){when(authorizations.requireHistoricalIdentity(9L,52L)).thenReturn(authorization);
  when(authorization.getConsumedAt()).thenReturn(null);
  assertThatThrownBy(()->service.record(9L,52L,new ResumeUploadExecutionDtos.ResultRequest("FAILED_PROVIDER",true,"safe")))
   .hasMessageContaining("not authorized to begin");verify(results,never()).saveAndFlush(any());}
}

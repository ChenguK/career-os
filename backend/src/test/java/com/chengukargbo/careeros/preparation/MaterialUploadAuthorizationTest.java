package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.materials.CareerMaterial;

class MaterialUploadAuthorizationTest {
 @Test void freezesResumeUploadOnlyPermissionAndDigest(){var authorization=authorization(material("a".repeat(64)));
  assertThat(authorization.isUploadAuthorized()).isTrue();assertThat(authorization.isRefillAuthorized()).isFalse();
  assertThat(authorization.isContextualAnswerAuthorized()).isFalse();assertThat(authorization.isSubmissionAuthorized()).isFalse();
  assertThat(authorization.getExternalId()).isEqualTo("_systemfield_resume");assertThat(authorization.getExpectedControlType()).isEqualTo("FILE");
  assertThat(authorization.getProvider()).isEqualTo("ASHBY");assertThat(authorization.getMaximumUploadInteractions()).isEqualTo(1);
  assertThat(authorization.getMaterialSha256()).hasSize(64);assertThat(authorization.getApprovedPlanHash()).hasSize(64);}
 @Test void refusesHistoricalMaterialWithoutDigest(){assertThatThrownBy(()->authorization(material(null)))
  .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("digest");}
 private MaterialUploadAuthorization authorization(CareerMaterial material){PreparationApproval approval=mock(PreparationApproval.class);
  when(approval.getVersionNumber()).thenReturn(3);when(approval.getPlanHash()).thenReturn("b".repeat(64));
  ApplicationFormTarget target=mock(ApplicationFormTarget.class);when(target.getNormalizedFormUrl()).thenReturn("https://jobs.ashbyhq.com/example/form");
  return new MaterialUploadAuthorization(mock(Application.class),mock(ApplicationPreparationSession.class),
   mock(FormObservationSnapshot.class),approval,8L,mock(PreparationExecutionAuthorization.class),mock(ApprovedFieldPlan.class),
   target,"ASHBY","SINGLE_FILE_UPLOAD","_systemfield_resume","FILE",1,material,
   OffsetDateTime.now(),OffsetDateTime.now().plusMinutes(10));}
 private CareerMaterial material(String digest){CareerMaterial material=mock(CareerMaterial.class);when(material.getContentSha256()).thenReturn(digest);
  when(material.getMaterialType()).thenReturn(CareerMaterial.MaterialType.RESUME);when(material.getStorageKey()).thenReturn("storage-key");
  when(material.getFileSize()).thenReturn(100L);when(material.getUpdatedAt()).thenReturn(OffsetDateTime.parse("2026-08-20T12:00:00Z"));return material;}
}

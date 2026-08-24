package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.materials.CareerMaterial;

class MaterialUploadAuthorizationTest {
 @Test void freezesResumeUploadOnlyPermissionAndDigest(){CareerMaterial material=material("a".repeat(64));var authorization=new MaterialUploadAuthorization(mock(Application.class),mock(ApplicationPreparationSession.class),mock(FormObservationSnapshot.class),mock(PreparationApproval.class),8L,mock(ApplicationFormTarget.class),"ASHBY","_systemfield_resume",material,OffsetDateTime.now(),OffsetDateTime.now().plusMinutes(10));assertThat(authorization.isUploadAuthorized()).isTrue();assertThat(authorization.isRefillAuthorized()).isFalse();assertThat(authorization.isContextualAnswerAuthorized()).isFalse();assertThat(authorization.isSubmissionAuthorized()).isFalse();assertThat(authorization.getExternalId()).isEqualTo("_systemfield_resume");assertThat(authorization.getMaximumUploadInteractions()).isEqualTo(1);assertThat(authorization.getMaterialSha256()).hasSize(64);}
 @Test void refusesHistoricalMaterialWithoutDigest(){assertThatThrownBy(()->new MaterialUploadAuthorization(mock(Application.class),mock(ApplicationPreparationSession.class),mock(FormObservationSnapshot.class),mock(PreparationApproval.class),8L,mock(ApplicationFormTarget.class),"ASHBY","_systemfield_resume",material(null),OffsetDateTime.now(),OffsetDateTime.now().plusMinutes(10))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("digest");}
 private CareerMaterial material(String digest){CareerMaterial material=mock(CareerMaterial.class);when(material.getContentSha256()).thenReturn(digest);when(material.getMaterialType()).thenReturn(CareerMaterial.MaterialType.RESUME);when(material.getStorageKey()).thenReturn("123e4567-e89b-12d3-a456-426614174000");when(material.getFileSize()).thenReturn(100L);return material;}
}

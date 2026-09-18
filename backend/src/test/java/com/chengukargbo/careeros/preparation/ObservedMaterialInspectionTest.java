package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.materials.*;
class ObservedMaterialInspectionTest {
 @Test void pdfCapabilityInspectsAbsenceWithoutGenerating(){
  var generated=mock(GeneratedCoverLetterService.class);
  var requirement=mock(ObservedMaterialRequirement.class);
  when(requirement.getMaterialType()).thenReturn(PreparationEnums.MaterialType.COVER_LETTER);
  when(requirement.getAcceptTypes()).thenReturn("application/pdf,.pdf");
  var readiness=new ObservedMaterialReadinessService(null,null,null,null,generated);
  assertThat(readiness.readinessAuthority(1L,requirement).source()).isEqualTo("NO_CURRENT_COVER_LETTER_ARTIFACT");
  verify(generated).currentArtifact(1L);verifyNoMoreInteractions(generated);
 }
 @Test void absentExistingArtifactIsAValueAndDoesNotInvokeGeneration(){
  var generated=mock(GeneratedCoverLetterService.class);when(generated.currentArtifact(1L)).thenReturn(Optional.empty());
  var requirement=mock(ObservedMaterialRequirement.class);when(requirement.getMaterialType()).thenReturn(PreparationEnums.MaterialType.COVER_LETTER);
  when(requirement.getAcceptTypes()).thenReturn(".docx");
  var readiness=new ObservedMaterialReadinessService(null,null,null,null,generated);
  assertThat(readiness.readinessAuthority(1L,requirement).available()).isFalse();
  verify(generated).currentArtifact(1L);verifyNoMoreInteractions(generated);
 }
 @Test void currentCompatibleArtifactCanBeInspectedWithoutGeneration(){
  var generated=mock(GeneratedCoverLetterService.class);var artifact=mock(CareerMaterial.class);
  when(artifact.getId()).thenReturn(7L);when(artifact.getOriginalFilename()).thenReturn("Sanitized_Role.docx");
  when(generated.currentArtifact(1L)).thenReturn(Optional.of(artifact));
  var requirement=mock(ObservedMaterialRequirement.class);when(requirement.getMaterialType()).thenReturn(PreparationEnums.MaterialType.COVER_LETTER);
  when(requirement.getAcceptTypes()).thenReturn(".docx");
  var readiness=new ObservedMaterialReadinessService(null,null,null,null,generated);
  assertThat(readiness.readinessAuthority(1L,requirement).materialId()).isEqualTo(7L);
  verify(generated).currentArtifact(1L);verifyNoMoreInteractions(generated);
 }
}

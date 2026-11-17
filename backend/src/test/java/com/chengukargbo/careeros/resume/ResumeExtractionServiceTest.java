package com.chengukargbo.careeros.resume;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.io.*;import java.time.*;import java.util.*;import org.apache.poi.xwpf.usermodel.*;
import org.junit.jupiter.api.*;import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.*;import tools.jackson.databind.ObjectMapper;
class ResumeExtractionServiceTest {
 @Test void docxExtractionIsBoundToExactMaterialDigest()throws Exception{
  var materials=mock(CareerMaterialRepository.class);var storage=mock(CareerMaterialStorage.class);
  var extractions=mock(ResumeExtractionRepository.class);var material=mock(CareerMaterial.class);
  byte[] bytes=docx("Experience\nFixture Corp | Engineer | Remote | 2024 - Present\n- Built Java APIs\nSkills\nJava, SQL");
  String digest=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
  when(material.isActive()).thenReturn(true);when(material.getId()).thenReturn(1L);when(material.getContentSha256()).thenReturn(digest);
  when(material.getUpdatedAt()).thenReturn(OffsetDateTime.now());when(material.getStorageKey()).thenReturn("fixture");
  when(material.getMimeType()).thenReturn("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
  when(materials.lockById(1L)).thenReturn(Optional.of(material));when(extractions.findByCareerMaterialId(1L)).thenReturn(List.of());
  when(extractions.findFirstByCareerMaterialIdAndStatusOrderByExtractedAtDesc(1L,ResumeExtraction.Status.CURRENT)).thenReturn(Optional.empty());
  when(storage.read("fixture")).thenReturn(new CareerMaterialStorage.StoredMaterial(new ByteArrayInputStream(bytes),bytes.length));
  when(extractions.save(any())).thenAnswer(i->i.getArgument(0));
  var service=new ResumeExtractionService(materials,storage,extractions,new StructuredResumeParser(),new ObjectMapper());
  var view=service.extract(1L);assertThat(view.materialDigest()).isEqualTo(digest);
  assertThat(view.schemaVersion()).isEqualTo("1.1");assertThat(view.structuredJson()).contains("Fixture Corp","Built Java APIs","Java");
 }
 @Test void digestChangeMakesOldExtractionUnavailable(){
  var materials=mock(CareerMaterialRepository.class);var storage=mock(CareerMaterialStorage.class);
  var extractions=mock(ResumeExtractionRepository.class);var material=mock(CareerMaterial.class);
  when(material.getContentSha256()).thenReturn("b".repeat(64));when(materials.findById(2L)).thenReturn(Optional.of(material));
  var old=new ResumeExtraction(2L,"a".repeat(64),OffsetDateTime.now(),"1.1","x","{}");
  when(extractions.findFirstByCareerMaterialIdAndStatusOrderByExtractedAtDesc(2L,ResumeExtraction.Status.CURRENT)).thenReturn(Optional.of(old));
  var service=new ResumeExtractionService(materials,storage,extractions,new StructuredResumeParser(),new ObjectMapper());
  assertThatThrownBy(()->service.current(2L)).isInstanceOf(BusinessValidationException.class).hasMessageContaining("stale");
 }
 @Test void artifactVersionTimestampAndActiveStateMustMatch(){
  var materials=mock(CareerMaterialRepository.class);var extractions=mock(ResumeExtractionRepository.class);var material=mock(CareerMaterial.class);var timestamp=OffsetDateTime.parse("2026-01-01T00:00:00Z");
  when(material.getContentSha256()).thenReturn("a".repeat(64));when(material.getUpdatedAt()).thenReturn(timestamp);when(material.isActive()).thenReturn(true);when(materials.findById(2L)).thenReturn(Optional.of(material));
  when(extractions.findFirstByCareerMaterialIdAndStatusOrderByExtractedAtDesc(2L,ResumeExtraction.Status.CURRENT)).thenReturn(Optional.of(new ResumeExtraction(2L,"a".repeat(64),timestamp,"1.1","x","{}")));
  var service=new ResumeExtractionService(materials,mock(CareerMaterialStorage.class),extractions,new StructuredResumeParser(),new ObjectMapper());
  assertThat(service.currentIfValid(2L)).isPresent();when(material.getUpdatedAt()).thenReturn(timestamp.plusSeconds(1));assertThat(service.currentIfValid(2L)).isEmpty();when(material.getUpdatedAt()).thenReturn(timestamp);when(material.isActive()).thenReturn(false);assertThat(service.currentIfValid(2L)).isEmpty();
 }
 private static byte[] docx(String text)throws Exception{try(var doc=new XWPFDocument();var out=new ByteArrayOutputStream()){for(String line:text.split("\\n")){doc.createParagraph().createRun().setText(line);}doc.write(out);return out.toByteArray();}}
}

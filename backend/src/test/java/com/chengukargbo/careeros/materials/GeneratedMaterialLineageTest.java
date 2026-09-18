package com.chengukargbo.careeros.materials;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.util.*;import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.resume.ResumeExtractionService;
import com.chengukargbo.careeros.generation.GenerationWritingPolicy;
import tools.jackson.databind.ObjectMapper;
class GeneratedMaterialLineageTest {
 @Test void everyBoundDependencyMustMatchAndHistoricalMissingLineageFailsClosed() throws Exception {
  var material=mock(CareerMaterial.class);var extraction=new ResumeExtractionService.View(4L,2L,"digest","1.1","CURRENT","{}",null);
  var data=new LinkedHashMap<String,Object>();data.put("applicationId",1L);data.put("resumeMaterialId",2L);data.put("resumeVersion","v1");data.put("extractionId",4L);data.put("extractionSchemaVersion","1.1");data.put("resumeDigest","digest");data.put("jobContextFingerprint","job");data.put("profileAuthorityHash","profile");data.put("instructionsVersion","instructions");data.put("generationPolicyVersion",GenerationWritingPolicy.VERSION);data.put("sha256","bytes");data.put("byteSize",100L);data.put("mimeType","application/pdf");data.put("filename","Ada_Example.pdf");data.put("rendererVersion",CoverLetterArtifactRenderer.PDF_VERSION);data.put("contentHash",HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest("letter".getBytes(java.nio.charset.StandardCharsets.UTF_8))));
  when(material.getGeneratedText()).thenReturn("letter");when(material.getContentSha256()).thenReturn("bytes");when(material.getFileSize()).thenReturn(100L);when(material.getMimeType()).thenReturn("application/pdf");when(material.getOriginalFilename()).thenReturn("Ada_Example.pdf");
  assertThat(GeneratedMaterialLineage.matches(material,1L,2L,"v1",extraction,"job","profile","instructions")).isFalse();
  var json=new ObjectMapper();when(material.getGenerationLineageJson()).thenReturn(json.writeValueAsString(data));
  assertThat(GeneratedMaterialLineage.matches(material,1L,2L,"v1",extraction,"job","profile","instructions")).isTrue();
  for(String key:data.keySet()) {var changed=new LinkedHashMap<>(data);changed.put(key,key.equals("byteSize")?101L:key.endsWith("Id")?99L:"changed");when(material.getGenerationLineageJson()).thenReturn(json.writeValueAsString(changed));assertThat(GeneratedMaterialLineage.matches(material,1L,2L,"v1",extraction,"job","profile","instructions")).as(key).isFalse();}
 }
}

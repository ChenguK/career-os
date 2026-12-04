package com.chengukargbo.careeros.materials;

import com.chengukargbo.careeros.generation.GenerationWritingPolicy;
import com.chengukargbo.careeros.resume.ResumeExtractionService;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

/** Historical missing lineage is not executable evidence. Never fabricate it. */
final class GeneratedMaterialLineage {
    static boolean matches(
            CareerMaterial material,
            Long applicationId,
            Long resumeId,
            String resumeVersion,
            ResumeExtractionService.View extraction,
            String jobFingerprint,
            String profileHash,
            String instructionsHash) {
        if (extraction == null || material.getGenerationLineageJson() == null) {
            return false;
        }
        try {
            var data = new ObjectMapper().readTree(material.getGenerationLineageJson());
            return data.path("applicationId").asLong() == applicationId
                    && data.path("resumeMaterialId").asLong() == resumeId
                    && Objects.equals(data.path("resumeVersion").asString(), resumeVersion)
                    && data.path("extractionId").asLong() == extraction.id()
                    && Objects.equals(
                            data.path("extractionSchemaVersion").asString(),
                            extraction.schemaVersion())
                    && Objects.equals(
                            data.path("resumeDigest").asString(), extraction.materialDigest())
                    && Objects.equals(data.path("jobContextFingerprint").asString(), jobFingerprint)
                    && Objects.equals(data.path("profileAuthorityHash").asString(), profileHash)
                    && Objects.equals(data.path("instructionsVersion").asString(), instructionsHash)
                    && Objects.equals(
                            data.path("generationPolicyVersion").asString(),
                            GenerationWritingPolicy.VERSION)
                    && Objects.equals(
                            data.path("rendererVersion").asString(),
                            CoverLetterArtifactRenderer.PDF.equals(material.getMimeType())
                                    ? CoverLetterArtifactRenderer.PDF_VERSION
                                    : "poi-docx-1")
                    && Objects.equals(
                            data.path("contentHash").asString(),
                            java.util.HexFormat.of()
                                    .formatHex(
                                            java.security.MessageDigest.getInstance("SHA-256")
                                                    .digest(
                                                            material.getGeneratedText()
                                                                    .getBytes(
                                                                            java.nio.charset
                                                                                    .StandardCharsets
                                                                                    .UTF_8))))
                    && Objects.equals(data.path("sha256").asString(), material.getContentSha256())
                    && data.path("byteSize").asLong() == material.getFileSize()
                    && Objects.equals(data.path("mimeType").asString(), material.getMimeType())
                    && Objects.equals(
                            data.path("filename").asString(), material.getOriginalFilename());
        } catch (Exception invalid) {
            return false;
        }
    }

    private GeneratedMaterialLineage() {}
}

package com.chengukargbo.careeros.resume;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.*;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.io.*;
import java.util.*;

@Service
@Transactional
public class ResumeExtractionService {
    public static final String SCHEMA = "1.1";
    private final CareerMaterialRepository materials;
    private final CareerMaterialStorage storage;
    private final ResumeExtractionRepository extractions;
    private final StructuredResumeParser parser;
    private final ObjectMapper json;

    public ResumeExtractionService(
            CareerMaterialRepository m,
            CareerMaterialStorage s,
            ResumeExtractionRepository e,
            StructuredResumeParser p,
            ObjectMapper j) {
        materials = m;
        storage = s;
        extractions = e;
        parser = p;
        json = j;
    }

    public View extract(Long materialId) {
        CareerMaterial m =
                materials
                        .lockById(materialId)
                        .orElseThrow(
                                () -> new BusinessValidationException("Resume material not found"));
        if (!m.isActive() || m.getDeletedAt() != null) {
            throw new BusinessValidationException("Resume is unavailable");
        }
        if (m.getContentSha256() == null) {
            throw new BusinessValidationException(
                    "Resume material requires a verified content digest");
        }
        var history = extractions.findByCareerMaterialId(materialId);
        for (var old : history) {
            if (!old.getMaterialDigest().equals(m.getContentSha256())
                    || !SCHEMA.equals(old.getExtractionSchemaVersion())) {
                old.stale();
            }
        }
        var existing =
                history.stream()
                        .filter(
                                old ->
                                        old.getStatus() != ResumeExtraction.Status.FAILED
                                                && old.getMaterialDigest()
                                                        .equals(m.getContentSha256())
                                                && SCHEMA.equals(old.getExtractionSchemaVersion()))
                        .findFirst();
        if (existing.isPresent()) {
            var cached = existing.get();
            if (cached.getStatus() != ResumeExtraction.Status.CURRENT
                    || !Objects.equals(cached.getMaterialUpdatedAt(), m.getUpdatedAt())) {
                cached.rebind(m.getUpdatedAt());
            }
            return view(cached);
        }
        try (var stored = storage.read(m.getStorageKey())) {
            byte[] bytes = stored.content().readAllBytes();
            String digest =
                    HexFormat.of()
                            .formatHex(
                                    java.security.MessageDigest.getInstance("SHA-256")
                                            .digest(bytes));
            if (!digest.equals(m.getContentSha256())) {
                throw new BusinessValidationException("Resume artifact digest mismatch");
            }
            String text = extractText(m.getMimeType(), bytes);
            if (text.isBlank()) {
                throw new BusinessValidationException("Resume contains no extractable text");
            }
            StructuredResume structure = parser.parse(text);
            ResumeExtraction value =
                    extractions.save(
                            new ResumeExtraction(
                                    m.getId(),
                                    m.getContentSha256(),
                                    m.getUpdatedAt(),
                                    SCHEMA,
                                    text,
                                    json.writeValueAsString(structure)));
            return view(value);
        } catch (BusinessValidationException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessValidationException("Resume text could not be extracted safely");
        }
    }

    @Transactional(readOnly = true)
    public Optional<View> currentIfValid(Long materialId) {
        var extraction =
                extractions.findFirstByCareerMaterialIdAndStatusOrderByExtractedAtDesc(
                        materialId, ResumeExtraction.Status.CURRENT);
        var material = materials.findById(materialId);
        return extraction
                .filter(
                        e ->
                                material.isPresent()
                                        && Objects.equals(
                                                e.getMaterialDigest(),
                                                material.get().getContentSha256())
                                        && SCHEMA.equals(e.getExtractionSchemaVersion())
                                        && material.get().isActive()
                                        && Objects.equals(
                                                e.getMaterialUpdatedAt(),
                                                material.get().getUpdatedAt()))
                .map(this::view);
    }

    @Transactional(readOnly = true)
    public View current(Long materialId) {
        return currentIfValid(materialId)
                .orElseThrow(
                        () ->
                                new BusinessValidationException(
                                        "Trusted resume extraction is missing or stale"));
    }

    @Transactional(readOnly = true, noRollbackFor = BusinessValidationException.class)
    public StructuredResume requireStructure(Long materialId) {
        try {
            return json.readValue(current(materialId).structuredJson(), StructuredResume.class);
        } catch (Exception e) {
            throw new BusinessValidationException("Trusted resume structure is unavailable");
        }
    }

    private String extractText(String mime, byte[] bytes) throws Exception {
        if ("application/pdf".equals(mime)) {
            try (var doc = Loader.loadPDF(bytes)) {
                return new PDFTextStripper().getText(doc);
            }
        }
        if (mime.contains("wordprocessingml")) {
            try (var doc = new XWPFDocument(new ByteArrayInputStream(bytes));
                    var extractor = new XWPFWordExtractor(doc)) {
                return extractor.getText();
            }
        }
        throw new BusinessValidationException("Supported trusted resume formats are PDF and DOCX");
    }

    private View view(ResumeExtraction e) {
        return new View(
                e.getId(),
                e.getCareerMaterialId(),
                e.getMaterialDigest(),
                e.getExtractionSchemaVersion(),
                e.getStatus().name(),
                e.getStructuredJson(),
                e.getExtractedAt());
    }

    public record View(
            Long id,
            Long careerMaterialId,
            String materialDigest,
            String schemaVersion,
            String status,
            String structuredJson,
            java.time.OffsetDateTime extractedAt) {}
}

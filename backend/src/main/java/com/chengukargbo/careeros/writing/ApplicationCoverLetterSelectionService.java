package com.chengukargbo.careeros.writing;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.*;

import org.apache.pdfbox.Loader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.*;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.*;

/** Read-only selection projection over existing CareerMaterial and writing lineage; no second selection store. */
@Service
@Transactional(readOnly = true)
public class ApplicationCoverLetterSelectionService {
    public record Selection(
            Long applicationId,
            Long materialId,
            Long artifactId,
            Long workspaceId,
            Long revisionId,
            Integer revisionNumber,
            String source,
            String originalFilename,
            String deliveryFilename,
            String mimeType,
            long bytes,
            String sha256,
            boolean selected,
            boolean ready,
            String issue,
            String approvalStatus,
            OffsetDateTime approvedAt) {}

    private final CareerMaterialRepository materials;
    private final CareerMaterialStorage storage;
    private final WritingArtifactRepository artifacts;
    private final WritingRevisionRepository revisions;
    private final GeneratedCoverLetterService legacy;
    private com.chengukargbo.careeros.applications.lock.ApplicationLockGuard locks;

    @org.springframework.beans.factory.annotation.Autowired
    void locks(com.chengukargbo.careeros.applications.lock.ApplicationLockGuard value) {
        locks = value;
    }

    public ApplicationCoverLetterSelectionService(
            CareerMaterialRepository m,
            CareerMaterialStorage s,
            WritingArtifactRepository a,
            WritingRevisionRepository r,
            GeneratedCoverLetterService l) {
        materials = m;
        storage = s;
        artifacts = a;
        revisions = r;
        legacy = l;
    }

    public Selection current(Long app, String accepts, long maximum) {
        var active =
                materials
                        .findByApplication_IdAndMaterialTypeOrderByGenerationVersionDescIdDesc(
                                app, CareerMaterial.MaterialType.COVER_LETTER)
                        .stream()
                        .filter(CareerMaterial::isActive)
                        .filter(m -> m.getDeletedAt() == null)
                        .toList();
        if (active.isEmpty()) {
            return absent(app, "No cover-letter document is selected.");
        }
        if (active.size() != 1) {
            return absent(
                    app,
                    "More than one active cover-letter document exists. CareerOS will not guess; selection needs reconciliation.");
        }
        var material = active.getFirst();
        var artifact = artifacts.findByMaterial_Id(material.getId()).orElse(null);
        boolean writingMaterial =
                artifact != null
                        || "APPLICATION_USER".equals(material.getArtifactScope())
                                && material.getGeneratedText() != null;
        String issue = null;
        if (material.getApplication() == null
                || !Objects.equals(material.getApplication().getId(), app)) {
            issue = "The selected document belongs to another application.";
        }
        if (artifact != null) {
            var owner = artifact.getRevision().getWritingContent();
            var latest =
                    revisions
                            .findFirstByWritingContent_IdOrderByNumberDesc(owner.getId())
                            .orElse(null);
            if (!artifact.isSelected() || !Objects.equals(owner.getApplicationId(), app)) {
                issue = "The writing artifact is not selected for this application.";
            } else if (latest == null) {
                issue = "The writing workspace is unavailable.";
            } else if (latest.getApprovedAt() == null) {
                issue = "The selected writing has no recorded wording approval.";
            } else {
                try {
                    WritingApprovalPolicy.select(latest, artifact.getRevision());
                } catch (BusinessValidationException invalid) {
                    issue = invalid.getMessage();
                }
            }
            String expectedMime =
                    artifact.getFormat() == WritingArtifact.Format.PDF
                            ? CoverLetterArtifactRenderer.PDF
                            : CoverLetterArtifactRenderer.DOCX;
            if (!Objects.equals(artifact.getSha256(), material.getContentSha256())
                    || artifact.getBytes() != material.getFileSize()
                    || !Objects.equals(artifact.getMime(), material.getMimeType())
                    || !expectedMime.equals(material.getMimeType())) {
                issue = "The selected document's integrity metadata is inconsistent.";
            }
        } else if (writingMaterial) {
            issue =
                    "The selected writing artifact reference is unavailable; its material provenance is preserved.";
        } else if (legacy.currentArtifact(app)
                .filter(m -> Objects.equals(m.getId(), material.getId()))
                .isEmpty()) {
            issue = "The selected cover-letter authority is no longer current.";
        }
        if (issue == null && !accepts(material.getMimeType(), accepts)) {
            issue =
                    "The selected document format does not satisfy this field. Choose an eligible PDF document.";
        }
        if (issue == null && (material.getFileSize() <= 0 || material.getFileSize() > maximum)) {
            issue = "The selected document exceeds this field's size limit or is empty.";
        }
        if (issue == null) {
            try (var stored = storage.read(material.getStorageKey())) {
                byte[] bytes =
                        stored.content().readNBytes((int) Math.min(maximum + 1, Integer.MAX_VALUE));
                String sha =
                        HexFormat.of()
                                .formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                if (bytes.length != material.getFileSize()
                        || !sha.equals(material.getContentSha256())) {
                    issue =
                            "The selected document's stored bytes do not match its integrity record.";
                } else if (CoverLetterArtifactRenderer.PDF.equals(material.getMimeType())) {
                    try (var pdf = Loader.loadPDF(bytes)) {
                        String text = new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
                        if (pdf.getNumberOfPages() < 1 || text.trim().length() < 20) {
                            issue = "The selected PDF has no readable cover-letter text.";
                        } else if (artifact != null
                                && !sameText(text, artifact.getRevision().getContent())) {
                            issue =
                                    "The selected PDF text does not match its approved writing revision.";
                        }
                    }
                } else if (CoverLetterArtifactRenderer.DOCX.equals(material.getMimeType())) {
                    try (var doc =
                            new org.apache.poi.xwpf.usermodel.XWPFDocument(
                                    new ByteArrayInputStream(bytes))) {
                        String text =
                                doc.getParagraphs().stream()
                                        .map(org.apache.poi.xwpf.usermodel.XWPFParagraph::getText)
                                        .reduce("", (a, b) -> a + "\n" + b);
                        if (text.isBlank()
                                || artifact != null
                                        && !sameText(text, artifact.getRevision().getContent())) {
                            issue =
                                    "The selected DOCX text does not match its approved writing revision.";
                        }
                    }
                }
            } catch (Exception unavailable) {
                issue =
                        "The selected document is unavailable or invalid. Choose a valid replacement.";
            }
        }
        var revision = artifact == null ? null : artifact.getRevision();
        String source =
                writingMaterial
                        ? "WRITING_WORKSPACE"
                        : "APPLICATION_USER".equals(material.getArtifactScope())
                                ? "APPLICANT_UPLOADED"
                                : "CAREEROS_GENERATED";
        String delivery =
                artifact == null
                                || material.getApplicantProfile() == null
                                || material.getApplication() == null
                        ? material.getOriginalFilename()
                        : WritingDocumentFilename.name(
                                material.getApplicantProfile().getFirstName()
                                        + " "
                                        + material.getApplicantProfile().getLastName(),
                                material.getApplication()
                                        .getJobOpportunity()
                                        .getCompany()
                                        .getName(),
                                revision.getWritingContent().getTitle(),
                                artifact.getFormat() == WritingArtifact.Format.PDF ? "pdf" : "docx",
                                null);
        return new Selection(
                app,
                material.getId(),
                artifact == null ? null : artifact.getId(),
                revision == null ? null : revision.getWritingContent().getId(),
                revision == null ? null : revision.getId(),
                revision == null ? null : revision.getNumber(),
                source,
                material.getOriginalFilename(),
                delivery,
                material.getMimeType(),
                material.getFileSize(),
                material.getContentSha256(),
                true,
                issue == null,
                issue,
                revision == null ? null : revision.getStatus().name(),
                revision == null ? null : revision.getApprovedAt());
    }

    private Selection absent(Long app, String issue) {
        return new Selection(
                app, null, null, null, null, null, "NONE", null, null, null, 0, null, false, false,
                issue, null, null);
    }

    private boolean sameText(String a, String b) {
        return a.replaceAll("\\s+", " ").trim().equals(b.replaceAll("\\s+", " ").trim());
    }

    public void requireReplacementConsent(
            Long app, Long chosenMaterial, Long expected, boolean confirmed) {
        if (locks != null) {
            locks.requireMaterialChange(app);
        }
        var active =
                materials
                        .findByApplication_IdAndMaterialTypeOrderByGenerationVersionDescIdDesc(
                                app, CareerMaterial.MaterialType.COVER_LETTER)
                        .stream()
                        .filter(CareerMaterial::isActive)
                        .filter(m -> m.getDeletedAt() == null)
                        .toList();
        if (active.size() > 1) {
            throw new BusinessValidationException(
                    "Multiple active cover letters require reconciliation before replacement.");
        }
        Long current = active.isEmpty() ? null : active.getFirst().getId();
        if (expected != null && !Objects.equals(expected, current)) {
            throw new BusinessValidationException(
                    "The cover-letter selection changed. Refresh before confirming a replacement.");
        }
        if (current != null
                && !Objects.equals(current, chosenMaterial)
                && (!confirmed || !Objects.equals(expected, current))) {
            throw new BusinessValidationException(
                    "Confirm replacement of the currently selected cover letter first.");
        }
    }

    @Transactional
    public void deselectWritingArtifacts(Long app) {
        artifacts
                .findByRevision_WritingContent_ApplicationIdOrderByIdDesc(app)
                .forEach(WritingArtifact::deselect);
    }

    private boolean accepts(String mime, String types) {
        if (types == null || types.isBlank()) {
            return true;
        }
        String extension =
                CoverLetterArtifactRenderer.PDF.equals(mime)
                        ? ".pdf"
                        : "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                                        .equals(mime)
                                ? ".docx"
                                : "";
        return Arrays.stream(types.split(","))
                .map(String::trim)
                .anyMatch(
                        t ->
                                t.equals("*/*")
                                        || t.equalsIgnoreCase(mime)
                                        || !extension.isEmpty() && t.equalsIgnoreCase(extension));
    }
}

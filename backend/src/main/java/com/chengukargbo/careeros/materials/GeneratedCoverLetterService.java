package com.chengukargbo.careeros.materials;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.generation.*;
import com.chengukargbo.careeros.humanreview.QuestionAssistanceService;
import com.chengukargbo.careeros.profile.*;

import org.apache.poi.xwpf.usermodel.*;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
@Transactional
public class GeneratedCoverLetterService {
    public enum AssistanceMode {
        FULL,
        LIMITED,
        HUMAN_ONLY
    }

    public record Status(
            Long id,
            int version,
            String filename,
            String sha256,
            long fileSize,
            String state,
            String text) {}

    private final ApplicationRepository applications;
    private final ApplicantProfileRepository profiles;
    private final CareerMaterialRepository materials;
    private final CareerMaterialStorage storage;
    private final ApplicationGenerationContextService contexts;
    private final CoverLetterArtifactRenderer renderer;
    private final ApplicantProfileService profileVersions;

    @org.springframework.beans.factory.annotation.Autowired
    public GeneratedCoverLetterService(
            ApplicationRepository a,
            ApplicantProfileRepository p,
            CareerMaterialRepository m,
            CareerMaterialStorage s,
            ApplicationGenerationContextService c,
            CoverLetterArtifactRenderer r,
            ApplicantProfileService pv) {
        applications = a;
        profiles = p;
        materials = m;
        storage = s;
        contexts = c;
        renderer = r;
        profileVersions = pv;
    }

    GeneratedCoverLetterService(
            ApplicationRepository a,
            ApplicantProfileRepository p,
            CareerMaterialRepository m,
            CareerMaterialStorage s,
            ApplicationGenerationContextService c,
            CoverLetterArtifactRenderer r) {
        this(a, p, m, s, c, r, null);
    }

    GeneratedCoverLetterService(
            ApplicationRepository a,
            ApplicantProfileRepository p,
            CareerMaterialRepository m,
            CareerMaterialStorage s,
            ApplicationGenerationContextService c) {
        this(a, p, m, s, c, new CoverLetterArtifactRenderer());
    }

    public boolean hasInstructions() {
        return profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                .map(
                        p ->
                                p.getCoverLetterInstructions() != null
                                        && !p.getCoverLetterInstructions().isBlank())
                .orElse(false);
    }

    private com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService selections;

    @org.springframework.beans.factory.annotation.Autowired
    void setSelections(
            @org.springframework.context.annotation.Lazy
                    com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService
                            value) {
        selections = value;
    }

    private CareerMaterial explicitSelection(Long app, String mime, long maximum) {
        if (selections == null) {
            return null;
        }
        var selected = selections.current(app, mime, maximum);
        if (!selected.selected()
                || !("WRITING_WORKSPACE".equals(selected.source())
                        || "APPLICANT_UPLOADED".equals(selected.source()))) {
            return null;
        }
        if (!selected.ready()) {
            throw new BusinessValidationException(
                    "The selected cover letter needs review: " + selected.issue());
        }
        return materials
                .findById(selected.materialId())
                .orElseThrow(
                        () ->
                                new BusinessValidationException(
                                        "Selected cover letter is unavailable"));
    }

    /** Readiness is inspection, not authority to generate an artifact. Absence is a value,
     * never a caught exception from another REQUIRED transaction. */
    @Transactional(readOnly = true)
    public Optional<CareerMaterial> currentArtifact(Long applicationId) {
        var app = applications.findById(applicationId).orElse(null);
        var p = profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElse(null);
        if (app == null || p == null || !p.isVerified()) {
            return Optional.empty();
        }
        var active =
                materials
                        .findFirstByApplication_IdAndMaterialTypeAndActiveTrueOrderByGenerationVersionDescIdDesc(
                                applicationId, CareerMaterial.MaterialType.COVER_LETTER);
        if (active.filter(
                        m ->
                                "APPLICATION_USER".equals(m.getArtifactScope())
                                        && m.getDeletedAt() == null
                                        && m.getContentSha256() != null
                                        && m.getGenerationLineageJson() != null)
                .isPresent()) {
            return active;
        }
        var resume =
                app.getResumeMaterial() != null
                        ? app.getResumeMaterial()
                        : p.getDefaultResumeMaterial();
        if (resume == null || !resume.isActive() || resume.getContentSha256() == null) {
            return Optional.empty();
        }
        String jobFingerprint = contexts.currentJobFingerprint(applicationId);
        if (jobFingerprint == null) {
            return Optional.empty();
        }
        String profileHash =
                hash(
                        String.join(
                                "|",
                                safe(p.getFirstName()),
                                safe(p.getLastName()),
                                safe(p.getEmail()),
                                safe(p.getPhone()),
                                String.valueOf(p.getLastVerifiedAt())));
        return active.filter(CareerMaterial::isApplicationGenerated)
                .filter(m -> m.getDeletedAt() == null)
                .filter(m -> Objects.equals(m.getJobContextFingerprint(), jobFingerprint))
                .filter(
                        m ->
                                Objects.equals(
                                        m.getInstructionsFingerprint(),
                                        hash(safe(p.getCoverLetterInstructions()))))
                .filter(m -> Objects.equals(m.getProfileFingerprint(), profileHash))
                .filter(m -> Objects.equals(m.getResumeFingerprint(), resume.getContentSha256()))
                .filter(
                        m ->
                                profileVersions != null
                                        && GeneratedMaterialLineage.matches(
                                                m,
                                                applicationId,
                                                resume.getId(),
                                                resume.getVersionLabel(),
                                                contexts.currentExtraction(resume.getId())
                                                        .orElse(null),
                                                jobFingerprint,
                                                profileVersions
                                                        .verifiedAuthorityHash()
                                                        .orElse(null),
                                                hash(safe(p.getCoverLetterInstructions()))));
    }

    private boolean lineageMatches(CareerMaterial material, ApplicationGenerationContext context) {
        return profileVersions != null
                && GeneratedMaterialLineage.matches(
                        material,
                        context.applicationId(),
                        context.resumeMaterialId(),
                        contexts.contextResumeVersion(context.applicationId()),
                        contexts.currentExtraction(context.resumeMaterialId()).orElse(null),
                        context.jobContextFingerprint(),
                        profileVersions.verifiedAuthorityHash().orElse(null),
                        hash(safe(context.coverLetterInstructions())));
    }

    public AssistanceMode assistance(String providerInstruction) {
        return switch (QuestionAssistanceService.classify(providerInstruction)) {
            case FULL_AI_ASSISTANCE -> AssistanceMode.FULL;
            case LIMITED_HUMAN_AUTHORSHIP_ASSISTANCE -> AssistanceMode.LIMITED;
            case HUMAN_ONLY_NO_AI_ASSISTANCE -> AssistanceMode.HUMAN_ONLY;
        };
    }

    public record Draft(
            String text,
            ApplicationGenerationContext evidence,
            String writingSource,
            List<String> rejectedInferences) {}

    public Draft draftWithEvidence(Long applicationId, String providerInstruction) {
        if (assistance(providerInstruction) != AssistanceMode.FULL) {
            throw new BusinessValidationException(
                    "Employer assistance policy does not permit AI-authored writing");
        }
        ApplicationGenerationContext context = contexts.build(applicationId, null, "Cover Letter");
        ApplicantProfile profile =
                profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .filter(ApplicantProfile::isVerified)
                        .orElseThrow();
        return new Draft(
                compose(context, profile),
                context,
                "CareerOS deterministic cover-letter composer; no prior user-authored style sample selected",
                List.of(
                        "No skill-duration or professional employment duration inferred from project technology mentions",
                        "No unverified technologies added to applicant experience"));
    }

    public String draftText(Long applicationId, String providerInstruction) {
        return draftWithEvidence(applicationId, providerInstruction).text();
    }

    public CareerMaterial ensureCurrent(
            Long applicationId, String externalControlId, String providerInstruction) {
        if (assistance(providerInstruction) != AssistanceMode.FULL) {
            throw new BusinessValidationException(
                    "Employer assistance policy requires Human Review for the cover letter");
        }
        CareerMaterial explicit =
                explicitSelection(
                        applicationId,
                        CoverLetterArtifactRenderer.DOCX,
                        HumanCoverLetterService.MAXIMUM_BYTES);
        if (explicit != null) {
            return explicit;
        }
        ApplicationGenerationContext c = contexts.build(applicationId, null, "Cover Letter");
        ApplicantProfile p =
                profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .filter(ApplicantProfile::isVerified)
                        .orElseThrow();
        String profileHash =
                hash(
                        String.join(
                                "|",
                                safe(p.getFirstName()),
                                safe(p.getLastName()),
                                safe(p.getEmail()),
                                safe(p.getPhone()),
                                String.valueOf(p.getLastVerifiedAt())));
        String instructionsHash = hash(safe(c.coverLetterInstructions()));
        var current =
                materials
                        .findFirstByApplication_IdAndMaterialTypeAndActiveTrueOrderByGenerationVersionDescIdDesc(
                                applicationId, CareerMaterial.MaterialType.COVER_LETTER)
                        .orElse(null);
        if (current != null
                && CoverLetterArtifactRenderer.DOCX.equals(current.getMimeType())
                && Objects.equals(current.getJobContextFingerprint(), c.jobContextFingerprint())
                && Objects.equals(current.getInstructionsFingerprint(), instructionsHash)
                && Objects.equals(current.getProfileFingerprint(), profileHash)
                && Objects.equals(current.getResumeFingerprint(), c.resumeDigest())
                && lineageMatches(current, c)) {
            return current;
        }
        if (current != null) {
            current.deactivate();
        }
        String text = compose(c, p);
        byte[] bytes = docx(text, p);
        String filename = filename(p, c);
        int version =
                materials
                                .findByApplication_IdAndMaterialTypeOrderByGenerationVersionDescIdDesc(
                                        applicationId, CareerMaterial.MaterialType.COVER_LETTER)
                                .stream()
                                .map(CareerMaterial::getGenerationVersion)
                                .filter(Objects::nonNull)
                                .max(Integer::compareTo)
                                .orElse(0)
                        + 1;
        String key = null;
        try {
            key = storage.store(new ByteArrayInputStream(bytes));
            CareerMaterial value =
                    CareerMaterial.generatedCoverLetter(
                            p,
                            applications.findById(applicationId).orElseThrow(),
                            filename,
                            key,
                            bytes,
                            hash(bytes),
                            version,
                            c.jobContextFingerprint(),
                            instructionsHash,
                            profileHash,
                            c.resumeDigest(),
                            text);
            if (profileVersions != null) {
                value.generatedLineage(
                        lineage(
                                c,
                                profileVersions.captureVerifiedVersion(),
                                filename,
                                new CoverLetterArtifactRenderer.Artifact(
                                        bytes,
                                        CoverLetterArtifactRenderer.DOCX,
                                        "docx",
                                        "poi-docx-1",
                                        0,
                                        text),
                                version,
                                instructionsHash,
                                profileHash,
                                text));
            }
            return materials.saveAndFlush(value);
        } catch (IOException e) {
            if (key != null) {
                try {
                    storage.delete(key);
                } catch (IOException ignored) {
                }
            }
            throw new BusinessValidationException("Generated Cover Letter could not be stored");
        }
    }

    public CareerMaterial ensureCurrentPdf(
            Long applicationId, String providerInstruction, long maximumBytes) {
        if (assistance(providerInstruction) != AssistanceMode.FULL) {
            throw new BusinessValidationException(
                    "Employer assistance policy requires Human Review for the cover letter");
        }
        CareerMaterial explicit =
                explicitSelection(applicationId, CoverLetterArtifactRenderer.PDF, maximumBytes);
        if (explicit != null) {
            return explicit;
        }
        ApplicationGenerationContext c = contexts.build(applicationId, null, "Cover Letter");
        ApplicantProfile p =
                profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .filter(ApplicantProfile::isVerified)
                        .orElseThrow();
        String
                profileHash =
                        hash(
                                String.join(
                                        "|",
                                        safe(p.getFirstName()),
                                        safe(p.getLastName()),
                                        safe(p.getEmail()),
                                        safe(p.getPhone()),
                                        String.valueOf(p.getLastVerifiedAt()))),
                instructionsHash = hash(safe(c.coverLetterInstructions()));
        var current =
                materials
                        .findFirstByApplication_IdAndMaterialTypeAndActiveTrueOrderByGenerationVersionDescIdDesc(
                                applicationId, CareerMaterial.MaterialType.COVER_LETTER)
                        .orElse(null);
        if (current != null
                && CoverLetterArtifactRenderer.PDF.equals(current.getMimeType())
                && Objects.equals(current.getJobContextFingerprint(), c.jobContextFingerprint())
                && Objects.equals(current.getInstructionsFingerprint(), instructionsHash)
                && Objects.equals(current.getProfileFingerprint(), profileHash)
                && Objects.equals(current.getResumeFingerprint(), c.resumeDigest())
                && current.getFileSize() <= maximumBytes
                && lineageMatches(current, c)) {
            return current;
        }
        if (current != null) {
            current.deactivate();
        }
        String text = compose(c, p);
        var artifact = renderer.pdf(text, p, maximumBytes);
        if (artifact.extractedText().contains("generationRules")
                || artifact.extractedText().contains("Cover Letter Instructions")) {
            throw new BusinessValidationException(
                    "Generated Cover Letter contains internal instructions");
        }
        String filename =
                clean(
                                p.getFirstName()
                                        + " "
                                        + p.getLastName()
                                        + " - "
                                        + safe(c.jobContext().company())
                                        + " - Cover Letter")
                        + ".pdf";
        int version =
                materials
                                .findByApplication_IdAndMaterialTypeOrderByGenerationVersionDescIdDesc(
                                        applicationId, CareerMaterial.MaterialType.COVER_LETTER)
                                .stream()
                                .map(CareerMaterial::getGenerationVersion)
                                .filter(Objects::nonNull)
                                .max(Integer::compareTo)
                                .orElse(0)
                        + 1;
        String lineage =
                lineage(
                        c,
                        profileVersions.captureVerifiedVersion(),
                        filename,
                        artifact,
                        version,
                        instructionsHash,
                        profileHash,
                        text);
        String key = null;
        try {
            key = storage.store(new ByteArrayInputStream(artifact.bytes()));
            CareerMaterial value =
                    CareerMaterial.generatedCoverLetter(
                            p,
                            applications.findById(applicationId).orElseThrow(),
                            filename,
                            artifact.mimeType(),
                            key,
                            artifact.bytes(),
                            hash(artifact.bytes()),
                            version,
                            c.jobContextFingerprint(),
                            instructionsHash,
                            profileHash,
                            c.resumeDigest(),
                            text);
            value.generatedLineage(lineage);
            return materials.saveAndFlush(value);
        } catch (IOException e) {
            if (key != null) {
                try {
                    storage.delete(key);
                } catch (IOException ignored) {
                }
            }
            throw new BusinessValidationException("Generated Cover Letter could not be stored");
        }
    }

    private String lineage(
            ApplicationGenerationContext c,
            ApplicantProfileService.VerifiedVersion profile,
            String filename,
            CoverLetterArtifactRenderer.Artifact artifact,
            int contentVersion,
            String instructionsHash,
            String profileHash,
            String content) {
        var extraction = contexts.trustedExtraction(c.resumeMaterialId());
        if (extraction == null || !Objects.equals(extraction.materialDigest(), c.resumeDigest())) {
            throw new BusinessValidationException("Trusted extraction lineage is unavailable");
        }
        var resume =
                materials
                        .findById(c.resumeMaterialId())
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Resume artifact lineage is unavailable"));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("applicationId", c.applicationId());
        data.put("jobContextFingerprint", c.jobContextFingerprint());
        data.put("profileVersionId", profile.id());
        data.put("profileVersion", profile.version());
        data.put("profileAuthorityHash", profile.authorityHash());
        data.put("profileFingerprint", profileHash);
        data.put("resumeMaterialId", c.resumeMaterialId());
        data.put("resumeVersion", safe(resume.getVersionLabel()));
        data.put("resumeDigest", c.resumeDigest());
        data.put("extractionId", extraction.id());
        data.put("extractionSchemaVersion", extraction.schemaVersion());
        data.put("instructionsVersion", instructionsHash);
        data.put("generationPolicyVersion", GenerationWritingPolicy.VERSION);
        data.put("contentVersion", contentVersion);
        data.put("contentHash", hash(content));
        data.put("rendererVersion", artifact.rendererVersion());
        data.put("filename", filename);
        data.put("mimeType", artifact.mimeType());
        data.put("byteSize", artifact.bytes().length);
        data.put("sha256", hash(artifact.bytes()));
        data.put("pageCount", artifact.pageCount());
        try {
            return new tools.jackson.databind.ObjectMapper().writeValueAsString(data);
        } catch (Exception e) {
            throw new BusinessValidationException(
                    "Generated material lineage could not be serialized");
        }
    }

    public Status status(Long applicationId) {
        var m =
                materials
                        .findFirstByApplication_IdAndMaterialTypeAndActiveTrueOrderByGenerationVersionDescIdDesc(
                                applicationId, CareerMaterial.MaterialType.COVER_LETTER)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Generated Cover Letter is unavailable"));
        return view(m);
    }

    public Download download(Long applicationId) {
        var m =
                materials
                        .findFirstByApplication_IdAndMaterialTypeAndActiveTrueOrderByGenerationVersionDescIdDesc(
                                applicationId, CareerMaterial.MaterialType.COVER_LETTER)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Generated Cover Letter is unavailable"));
        return new Download(bytes(m), m.getOriginalFilename(), m.getMimeType());
    }

    public CareerMaterial revise(Long applicationId, String text) {
        if (text == null || text.isBlank()) {
            throw new BusinessValidationException("Cover Letter text is required");
        }
        var prior =
                materials
                        .findFirstByApplication_IdAndMaterialTypeAndActiveTrueOrderByGenerationVersionDescIdDesc(
                                applicationId, CareerMaterial.MaterialType.COVER_LETTER)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Generated Cover Letter is unavailable"));
        if ("APPLICATION_USER".equals(prior.getArtifactScope())) {
            throw new BusinessValidationException(
                    "Edit or replace this document through its original writing or upload workflow; the selected document was not changed.");
        }
        ApplicantProfile p =
                profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElseThrow();
        byte[] bytes =
                CoverLetterArtifactRenderer.PDF.equals(prior.getMimeType())
                        ? renderer.pdf(text.trim(), p, 5242880).bytes()
                        : docx(text.trim(), p);
        String key = null;
        try {
            key = storage.store(new ByteArrayInputStream(bytes));
            prior.deactivate();
            CareerMaterial next =
                    CareerMaterial.generatedCoverLetter(
                            p,
                            applications.findById(applicationId).orElseThrow(),
                            prior.getOriginalFilename(),
                            prior.getMimeType(),
                            key,
                            bytes,
                            hash(bytes),
                            prior.getGenerationVersion() + 1,
                            prior.getJobContextFingerprint(),
                            prior.getInstructionsFingerprint(),
                            prior.getProfileFingerprint(),
                            prior.getResumeFingerprint(),
                            text.trim());
            if (CoverLetterArtifactRenderer.PDF.equals(prior.getMimeType())) {
                next.generatedLineage(editedLineage(prior, bytes, text.trim()));
            }
            return materials.saveAndFlush(next);
        } catch (IOException e) {
            if (key != null) {
                try {
                    storage.delete(key);
                } catch (IOException ignored) {
                }
            }
            throw new BusinessValidationException("Edited Cover Letter could not be stored");
        }
    }

    private String editedLineage(CareerMaterial prior, byte[] bytes, String text) {
        try {
            Map<String, Object> data =
                    new tools.jackson.databind.ObjectMapper()
                            .readValue(prior.getGenerationLineageJson(), Map.class);
            data.put("contentVersion", prior.getGenerationVersion() + 1);
            data.put("contentHash", hash(text));
            data.put("sha256", hash(bytes));
            data.put("byteSize", bytes.length);
            data.put("revisionSource", "USER_EDIT");
            return new tools.jackson.databind.ObjectMapper().writeValueAsString(data);
        } catch (Exception e) {
            throw new BusinessValidationException("Edited PDF lineage is unavailable");
        }
    }

    public void cleanup(Long applicationId, String reason) {
        for (var m :
                materials.findByApplication_IdAndMaterialTypeOrderByGenerationVersionDescIdDesc(
                        applicationId, CareerMaterial.MaterialType.COVER_LETTER)) {
            if (m.getDeletedAt() != null) {
                continue;
            }
            try {
                storage.delete(m.getStorageKey());
                m.markDeleted(reason);
            } catch (IOException e) {
                m.markCleanupPending();
            }
            materials.save(m);
        }
    }

    public byte[] bytes(CareerMaterial m) {
        if (!m.isApplicationGenerated()
                || m.getMaterialType() != CareerMaterial.MaterialType.COVER_LETTER
                || m.getDeletedAt() != null) {
            throw new BusinessValidationException("Generated Cover Letter bytes are unavailable");
        }
        try (var stored = storage.read(m.getStorageKey())) {
            byte[] bytes = stored.content().readAllBytes();
            if (!hash(bytes).equals(m.getContentSha256())) {
                throw new BusinessValidationException("Generated Cover Letter digest mismatch");
            }
            return bytes;
        } catch (IOException e) {
            throw new BusinessValidationException("Generated Cover Letter bytes are unavailable");
        }
    }

    private Status view(CareerMaterial m) {
        return new Status(
                m.getId(),
                m.getGenerationVersion(),
                m.getOriginalFilename(),
                m.getContentSha256(),
                m.getFileSize(),
                m.isCleanupPending()
                        ? "CLEANUP_PENDING"
                        : m.getDeletedAt() != null ? "DELETED" : m.isActive() ? "STORED" : "STALE",
                m.getGeneratedText());
    }

    public record Download(byte[] bytes, String filename, String mimeType) {}

    private String compose(ApplicationGenerationContext c, ApplicantProfile p) {
        var jobs = c.resume().employment();
        var sourceSkills =
                c.resume().skills().stream().map(x -> x.name()).filter(Objects::nonNull).toList();
        var matches =
                c.jobContext().technologies().stream()
                        .filter(
                                t ->
                                        sourceSkills.stream().anyMatch(s -> s.equalsIgnoreCase(t))
                                                || c.resume().projects().stream()
                                                        .anyMatch(
                                                                project ->
                                                                        project
                                                                                .technologies()
                                                                                .stream()
                                                                                .anyMatch(
                                                                                        s ->
                                                                                                s
                                                                                                        .equalsIgnoreCase(
                                                                                                                t))))
                        .limit(4)
                        .toList();
        var skills = matches.isEmpty() ? sourceSkills.stream().limit(4).toList() : matches;
        String role = safe(c.jobContext().role()), company = safe(c.jobContext().company());
        if (role.isBlank() || company.isBlank() || skills.isEmpty()) {
            throw new BusinessValidationException(
                    "Applicant and job evidence is insufficient for a truthful Cover Letter");
        }
        String experience =
                jobs.stream()
                        .filter(j -> j.title() != null && !j.title().isBlank())
                        .sorted(Comparator.comparing(j -> !j.title().equalsIgnoreCase(role)))
                        .limit(1)
                        .map(j -> j.title() + (j.employer() == null ? "" : " at " + j.employer()))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Trusted resume experience is required for Cover Letter generation"));
        List<String> examples =
                jobs.stream()
                        .filter(j -> j.title() != null && j.title().equalsIgnoreCase(role))
                        .flatMap(
                                j ->
                                        java.util.stream.Stream.concat(
                                                j.achievements().stream(),
                                                j.responsibilities().stream()))
                        .filter(v -> v != null && !v.isBlank())
                        .limit(2)
                        .toList();
        if (examples.isEmpty()) {
            examples =
                    jobs.stream()
                            .flatMap(
                                    j ->
                                            java.util.stream.Stream.concat(
                                                    j.achievements().stream(),
                                                    j.responsibilities().stream()))
                            .filter(v -> v != null && !v.isBlank())
                            .limit(2)
                            .toList();
        }
        if (examples.isEmpty()) {
            throw new BusinessValidationException(
                    "Trusted resume evidence is required for Cover Letter generation");
        }
        StringBuilder out = new StringBuilder("Dear Hiring Team,\n\n");
        out.append("Full-stack application development with ")
                .append(String.join(", ", skills))
                .append(" is the experience I would bring to the ")
                .append(role)
                .append(" position at ")
                .append(company)
                .append(". My background includes ")
                .append(experience)
                .append(".\n\n");
        out.append(String.join(" ", examples)).append(" ");
        c.resume().projects().stream()
                .filter(
                        project ->
                                project.description() != null && !project.description().isBlank())
                .limit(1)
                .forEach(
                        project ->
                                out.append("My ")
                                        .append(project.name())
                                        .append(" project provides another example: ")
                                        .append(project.description().replace('\n', ' '))
                                        .append(" "));
        out.append("\n\n");
        var priorities =
                c.jobContext().responsibilities().stream()
                        .filter(v -> v.length() <= 200)
                        .limit(3)
                        .toList();
        if (!priorities.isEmpty()) {
            out.append("The role's stated priorities include:\n");
            priorities.forEach(v -> out.append("- ").append(v).append("\n"));
            out.append("\n");
        }
        out.append(
                        "I would welcome a conversation about how my application-development experience could support this work and where the team's needs extend beyond the technologies documented in my resume. Thank you for considering my application.\n\nSincerely,\n")
                .append(p.getFirstName())
                .append(" ")
                .append(p.getLastName());
        String text = out.toString();
        if (text.trim().split("\\s+").length > 350) {
            throw new BusinessValidationException(
                    "Cover Letter exceeds the concise writing policy");
        }
        return text;
    }

    private byte[] docx(String text, ApplicantProfile p) {
        try (XWPFDocument d = new XWPFDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var section = d.getDocument().getBody().addNewSectPr();
            CTPageMar margin = section.addNewPgMar();
            margin.setTop(1440);
            margin.setBottom(1440);
            margin.setLeft(1440);
            margin.setRight(1440);
            XWPFParagraph header = d.createParagraph();
            XWPFRun name = header.createRun();
            name.setBold(true);
            name.setFontFamily("Aptos");
            name.setFontSize(12);
            name.setText((p.getFirstName() + " " + p.getLastName()).trim());
            List<String> contact = new ArrayList<>();
            if (p.getEmail() != null && !p.getEmail().isBlank()) {
                contact.add(p.getEmail().trim());
            }
            if (p.getPhone() != null && !p.getPhone().isBlank()) {
                contact.add(p.getPhone().trim());
            }
            if (!contact.isEmpty()) {
                XWPFParagraph cp = d.createParagraph();
                XWPFRun cr = cp.createRun();
                cr.setFontFamily("Aptos");
                cr.setFontSize(10);
                cr.setText(String.join(" | ", contact));
            }
            for (String para : text.split("\\n\\n")) {
                XWPFParagraph xp = d.createParagraph();
                xp.setSpacingAfter(180);
                XWPFRun run = xp.createRun();
                run.setFontFamily("Aptos");
                run.setFontSize(11);
                String[] lines = para.split("\\n");
                for (int i = 0; i < lines.length; i++) {
                    if (i > 0) {
                        run.addBreak();
                    }
                    run.setText(lines[i]);
                }
            }
            d.getProperties().getCoreProperties().setCreator("");
            d.getProperties().getCoreProperties().setTitle("Cover Letter");
            d.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("DOCX generation failed", e);
        }
    }

    private String filename(ApplicantProfile p, ApplicationGenerationContext c) {
        return clean(p.getFirstName() + "_" + p.getLastName() + "_" + safe(c.jobContext().role()))
                + ".docx";
    }

    private String clean(String v) {
        String x = v.replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", "");
        return x.substring(0, Math.min(x.length(), 220));
    }

    private String safe(String v) {
        return v == null ? "" : v;
    }

    private String hash(String v) {
        return hash(v.getBytes(StandardCharsets.UTF_8));
    }

    private String hash(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

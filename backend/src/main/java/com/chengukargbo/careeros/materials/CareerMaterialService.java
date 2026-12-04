package com.chengukargbo.careeros.materials;

import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.automation.PreparationReadinessChanged;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.CareerMaterialDtos.Response;
import com.chengukargbo.careeros.profile.*;
import com.chengukargbo.careeros.resume.ResumeExtractionService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipInputStream;

@Service
@Transactional
public class CareerMaterialService {
    static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    private static final String PDF = "application/pdf";
    private static final String DOCX =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private final CareerMaterialRepository materials;
    private final ApplicantProfileRepository profiles;
    private final CareerMaterialStorage storage;
    private final ApplicationEventPublisher events;
    private final ResumeExtractionService resumeExtraction;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Autowired
    public CareerMaterialService(
            CareerMaterialRepository materials,
            ApplicantProfileRepository profiles,
            ApplicationRepository applications,
            CareerMaterialStorage storage,
            ApplicationEventPublisher events,
            ResumeExtractionService resumeExtraction) {
        this.materials = materials;
        this.profiles = profiles;
        this.storage = storage;
        this.events = events;
        this.resumeExtraction = resumeExtraction;
    }

    public CareerMaterialService(
            CareerMaterialRepository m,
            ApplicantProfileRepository p,
            ApplicationRepository a,
            CareerMaterialStorage s,
            ApplicationEventPublisher e) {
        this(m, p, a, s, e, null);
    }

    @Transactional(readOnly = true)
    public List<Response> list() {
        ApplicantProfile p = profile();
        return materials
                .findByApplicantProfileIdOrderByActiveDescDisplayNameAscIdAsc(p.getId())
                .stream()
                .filter(
                        m ->
                                m.getDeletedAt() == null
                                        && m.getMaterialType() == CareerMaterial.MaterialType.RESUME
                                        && !m.isApplicationScoped())
                .map(m -> response(m, p))
                .toList();
    }

    public Response upload(
            MultipartFile file,
            String displayName,
            String targetJobFamily,
            String targetSeniority,
            String versionLabel,
            String notes) {
        ApplicantProfile profile = profile();
        if (file == null || file.isEmpty()) {
            throw new BusinessValidationException("Resume file is required");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BusinessValidationException("Resume file exceeds the 5 MB limit");
        }
        String original = sanitize(file.getOriginalFilename());
        String mime = validate(original, file);
        String key = null;
        try {
            byte[] bytes = file.getBytes();
            key = storage.store(new ByteArrayInputStream(bytes));
            CareerMaterial material =
                    new CareerMaterial(
                            profile,
                            limited(
                                    required(displayName, "Display name is required"),
                                    200,
                                    "Display name"),
                            original,
                            key,
                            mime,
                            bytes.length,
                            sha256(bytes),
                            normalize(notes),
                            limited(normalize(targetJobFamily), 120, "Target job family"),
                            limited(normalize(targetSeniority), 80, "Target seniority"),
                            limited(normalize(versionLabel), 100, "Version label"));
            CareerMaterial saved = materials.saveAndFlush(material);
            if (resumeExtraction != null) {
                resumeExtraction.extract(saved.getId());
            }
            return response(saved, profile);
        } catch (IOException ex) {
            if (key != null) {
                try {
                    storage.delete(key);
                } catch (IOException ignored) {
                }
            }
            throw new BusinessValidationException("Resume file could not be stored");
        } catch (RuntimeException ex) {
            if (key != null) {
                try {
                    storage.delete(key);
                } catch (IOException ignored) {
                }
            }
            throw ex;
        }
    }

    public Response setDefault(Long id) {
        ApplicantProfile p = profile();
        CareerMaterial m = editable(id, p);
        if (!m.isActive()) {
            throw new BusinessValidationException(
                    "Only an active resume can be the profile default");
        }
        p.setDefaultResumeMaterial(m);
        profiles.saveAndFlush(p);
        changed();
        return response(m, p);
    }

    public Response deactivate(Long id) {
        ApplicantProfile p = profile();
        CareerMaterial m = editable(id, p);
        m.deactivate();
        if (p.getDefaultResumeMaterial() != null
                && p.getDefaultResumeMaterial().getId().equals(id)) {
            p.setDefaultResumeMaterial(null);
        }
        materials.save(m);
        profiles.saveAndFlush(p);
        changed();
        return response(m, p);
    }

    public Response rename(Long id, String name) {
        var profile = profile();
        var material = editable(id, profile);
        material.rename(limited(required(name, "Display name is required"), 200, "Display name"));
        return response(materials.saveAndFlush(material), profile);
    }

    public Response restore(Long id) {
        var profile = profile();
        var material = editable(id, profile);
        material.activate();
        materials.saveAndFlush(material);
        changed();
        return response(material, profile);
    }

    public Response replace(Long id, MultipartFile file) {
        var profile = profile();
        var old = editable(id, profile);
        var replacement =
                upload(
                        file,
                        old.getDisplayName(),
                        null,
                        old.getTargetSeniority(),
                        old.getVersionLabel(),
                        old.getNotes());
        var key = materials.findById(replacement.id()).orElseThrow().getStorageKey();
        org.springframework.transaction.support.TransactionSynchronizationManager
                .registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            @Override
                            public void afterCompletion(int status) {
                                if (status == STATUS_ROLLED_BACK) {
                                    try {
                                        storage.delete(key);
                                    } catch (IOException ignored) {
                                    }
                                }
                            }
                        });
        jdbc.update(
                """
            insert into resume_routing_profiles(material_id, profile_json, material_digest)
            select ?,profile_json,material_digest from resume_routing_profiles where material_id=?
            """,
                replacement.id(),
                id);
        old.deactivate();
        clearDefault(profile, id);
        clearUnapprovedSelections(id);
        changed();
        return response(materials.findById(replacement.id()).orElseThrow(), profile);
    }

    private CareerMaterial editable(Long id, ApplicantProfile profile) {
        var material =
                materials
                        .lockById(id)
                        .orElseThrow(() -> new BusinessValidationException("Résumé not found"));
        if (!Objects.equals(material.getApplicantProfile().getId(), profile.getId())
                || material.getMaterialType() != CareerMaterial.MaterialType.RESUME
                || material.isApplicationScoped()
                || material.getDeletedAt() != null) {
            throw new BusinessValidationException("Résumé is unavailable");
        }
        return material;
    }

    private void clearDefault(ApplicantProfile profile, Long id) {
        if (profile.getDefaultResumeMaterial() != null
                && Objects.equals(profile.getDefaultResumeMaterial().getId(), id)) {
            profile.setDefaultResumeMaterial(null);
            profiles.saveAndFlush(profile);
        }
    }

    private void clearUnapprovedSelections(Long id) {
        jdbc.update(
                """
            update applications a set resume_material_id=null, updated_at=now()
            where a.resume_material_id=? and a.status in ('SAVED','PREPARING') and a.application_date is null
              and not exists(select 1 from application_locks l where l.application_id=a.id and l.lock_state<>'NOT_SUBMITTED')
              and not exists(select 1 from preparation_approvals p where p.application_id=a.id)
              and not exists(select 1 from approved_material_plans m join application_preparation_sessions p on p.id=m.session_id where p.application_id=a.id)
              and not exists(select 1 from application_execution_operations o where o.application_id=a.id)
              and not exists(select 1 from material_upload_authorizations u where u.application_id=a.id)
              and not exists(select 1 from submission_authorizations s where s.application_id=a.id)
              and not exists(select 1 from human_finalization_boundaries h where h.application_id=a.id)
              and not exists(select 1 from supervised_browser_sessions s where s.application_id=a.id and ended_at is null)
            """,
                id);
    }

    public record DeletionImpact(
            long selections,
            long activeSessions,
            long approvals,
            long uploadAuthorizations,
            long selectionEvents,
            boolean shared) {}

    @Transactional(readOnly = true)
    public DeletionImpact deletionImpact(Long id) {
        var material = owned(id, profile());
        return jdbc.query(
                """
            select (select count(*) from applications where resume_material_id=?),
                   (select count(*) from application_preparation_sessions s join applications a on a.id=s.application_id
                         where a.resume_material_id=? and s.completed_at is null),
                   (select count(*) from preparation_approval_items where material_id=?)
                        + (select count(*) from approved_material_plans where career_material_id=?),
                   (select count(*) from material_upload_authorizations where career_material_id=?),
                   (select count(*) from application_resume_selection_events where previous_material_id=? or selected_material_id=?)
            """,
                rows -> {
                    rows.next();
                    return new DeletionImpact(
                            rows.getLong(1),
                            rows.getLong(2),
                            rows.getLong(3),
                            rows.getLong(4),
                            rows.getLong(5),
                            materials.existsByStorageKeyAndIdNotAndDeletedAtIsNull(
                                    material.getStorageKey(), id));
                },
                id,
                id,
                id,
                id,
                id,
                id,
                id);
    }

    public static final class Deletion {
        private String bytes;

        private Deletion(String bytes) {
            this.bytes = bytes;
        }

        public String getBytes() {
            return bytes;
        }
    }

    public Deletion delete(Long id) {
        var profile = profile();
        var material = editable(id, profile);
        clearDefault(profile, id);
        material.markDeleted("APPLICANT_DELETED");
        materials.saveAndFlush(material);
        clearUnapprovedSelections(id);
        jdbc.update("delete from resume_routing_profiles where material_id=?", id);
        jdbc.update("delete from resume_extractions where career_material_id=?", id);
        String key = material.getStorageKey();
        boolean retained =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                """
            select exists(select 1 from material_upload_authorizations where career_material_id=?)
                or exists(select 1 from approved_material_plans where career_material_id=?)
                or exists(select 1 from preparation_approval_items where material_id=?)
            """,
                                Boolean.class,
                                id,
                                id,
                                id));
        boolean shared = materials.existsByStorageKeyAndIdNotAndDeletedAtIsNull(key, id);
        var result =
                new Deletion(
                        shared
                                ? "SHARED"
                                : retained
                                        ? "RETAINED_FOR_APPLICATION_HISTORY"
                                        : "CLEANUP_PENDING");
        if (!retained && !shared) {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .registerSynchronization(
                            new org.springframework.transaction.support
                                    .TransactionSynchronization() {
                                @Override
                                public void afterCommit() {
                                    try {
                                        storage.delete(key);
                                        result.bytes = "REMOVED";
                                    } catch (IOException failure) {
                                        result.bytes = "CLEANUP_FAILED";
                                    }
                                }
                            });
        }
        changed();
        return result;
    }

    @Transactional(readOnly = true)
    public Download download(Long id) {
        ApplicantProfile p = profile();
        CareerMaterial m = owned(id, p);
        if (m.getDeletedAt() != null) {
            throw new BusinessValidationException("Résumé was deleted");
        }
        try {
            CareerMaterialStorage.StoredMaterial stored = storage.read(m.getStorageKey());
            return new Download(
                    stored.content().readAllBytes(), m.getMimeType(), m.getOriginalFilename());
        } catch (IOException ex) {
            throw new BusinessValidationException("Resume file is unavailable");
        }
    }

    public CareerMaterial lockOwnedActiveResume(Long id) {
        var material = editable(id, profile());
        if (!material.isActive()) {
            throw new BusinessValidationException("Selected résumé is archived");
        }
        return material;
    }

    public CareerMaterial requireOwnedActive(Long id) {
        CareerMaterial m = owned(id, profile());
        if (m.getMaterialType() != CareerMaterial.MaterialType.RESUME || m.isApplicationScoped()) {
            throw new BusinessValidationException("Selected material is not a reusable résumé");
        }
        if (!m.isActive() || m.getDeletedAt() != null) {
            throw new BusinessValidationException("Selected resume is archived");
        }
        return m;
    }

    private ApplicantProfile profile() {
        return profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                .orElseThrow(
                        () ->
                                new BusinessValidationException(
                                        "Save the applicant profile before adding career materials"));
    }

    private CareerMaterial owned(Long id, ApplicantProfile p) {
        CareerMaterial m =
                materials
                        .findById(id)
                        .orElseThrow(
                                () -> new BusinessValidationException("Resume material not found"));
        if (!m.getApplicantProfile().getId().equals(p.getId())) {
            throw new BusinessValidationException(
                    "Resume material does not belong to the applicant profile");
        }
        return m;
    }

    private Response response(CareerMaterial m, ApplicantProfile p) {
        return new Response(
                m.getId(),
                p.getId(),
                m.getMaterialType(),
                m.getDisplayName(),
                m.getOriginalFilename(),
                m.getMimeType(),
                m.getFileSize(),
                m.isActive(),
                m.getNotes(),
                m.getTargetJobFamily(),
                m.getTargetSeniority(),
                m.getVersionLabel(),
                p.getDefaultResumeMaterial() != null
                        && p.getDefaultResumeMaterial().getId().equals(m.getId()),
                m.getCreatedAt(),
                m.getUpdatedAt(),
                routingSummary(m),
                storage.available(m.getStorageKey()));
    }

    private CareerMaterialDtos.RoutingSummary routingSummary(CareerMaterial material) {
        if (jdbc == null) {
            return null;
        }
        return jdbc.query(
                """
             select profile_json::jsonb->>'primaryFamily',
                    array(select jsonb_array_elements_text(profile_json::jsonb->'additionalFamilies')),
                    array(select jsonb_array_elements_text(profile_json::jsonb->'specialties')),
                    array(select jsonb_array_elements_text(profile_json::jsonb->'titles')),
                    material_digest is not distinct from ?
             from resume_routing_profiles where material_id=?
             """,
                rows ->
                        rows.next()
                                ? new CareerMaterialDtos.RoutingSummary(
                                        rows.getString(1),
                                        List.of((String[]) rows.getArray(2).getArray()),
                                        List.of((String[]) rows.getArray(3).getArray()),
                                        List.of((String[]) rows.getArray(4).getArray()),
                                        rows.getBoolean(5))
                                : null,
                material.getContentSha256(),
                material.getId());
    }

    private String validate(String name, MultipartFile file) {
        String lower = name.toLowerCase(Locale.ROOT);
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException ex) {
            throw new BusinessValidationException("Resume file could not be read");
        }
        if (lower.endsWith(".pdf")
                && data.length >= 5
                && new String(data, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)
                        .equals("%PDF-")) {
            return PDF;
        }
        if (lower.endsWith(".docx") && isDocx(data)) {
            return DOCX;
        }
        throw new BusinessValidationException("Resume must be a valid PDF or DOCX file");
    }

    private boolean isDocx(byte[] data) {
        boolean content = false, document = false;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            for (var e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                if ("[Content_Types].xml".equals(e.getName())) {
                    content = true;
                }
                if ("word/document.xml".equals(e.getName())) {
                    document = true;
                }
            }
        } catch (IOException ex) {
            return false;
        }
        return content && document;
    }

    private String sanitize(String value) {
        String name = value == null ? "resume" : value.replace('\\', '/');
        name =
                name.substring(name.lastIndexOf('/') + 1)
                        .replaceAll("[^A-Za-z0-9._ -]", "_")
                        .replaceAll("\\.{2,}", ".")
                        .trim();
        return name.isBlank() ? "resume" : name.substring(0, Math.min(name.length(), 255));
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String required(String value, String message) {
        String n = normalize(value);
        if (n == null) {
            throw new BusinessValidationException(message);
        }
        return n;
    }

    private String limited(String value, int max, String label) {
        if (value != null && value.length() > max) {
            throw new BusinessValidationException(
                    label + " must not exceed " + max + " characters");
        }
        return value;
    }

    private String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private void changed() {
        events.publishEvent(PreparationReadinessChanged.allApplications());
    }

    public record Download(byte[] content, String mimeType, String filename) {}
}

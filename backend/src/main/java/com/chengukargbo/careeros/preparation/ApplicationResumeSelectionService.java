package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.ApplicationLockGuard;
import com.chengukargbo.careeros.automation.PreparationReadinessChanged;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.profile.*;
import com.chengukargbo.careeros.resume.ResumeRouting;
import com.chengukargbo.careeros.resume.ResumeRoutingService;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** Applicant selection over the existing application resume pointer, not a second inventory. */
@Service
@Transactional(readOnly = true)
public class ApplicationResumeSelectionService {
    public record Choice(
            Long id,
            String filename,
            String mimeType,
            long bytes,
            String source,
            java.time.OffsetDateTime createdAt,
            boolean selected,
            boolean eligible,
            String issue) {}

    public record Packet(
            Long applicationId,
            Long selectedMaterialId,
            boolean ready,
            String acceptedFormats,
            Long maximumBytes,
            List<Choice> choices) {}

    public record Select(Long materialId, Long expectedMaterialId, boolean confirmed) {}

    private final ApplicationRepository applications;
    private final ApplicantProfileRepository profiles;
    private final CareerMaterialRepository materials;
    private final MaterialContentVerificationService integrity;
    private final FormObservationSnapshotRepository snapshots;
    private final ObservedMaterialRequirementRepository requirements;
    private final ApplicationLockGuard locks;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;

    public ApplicationResumeSelectionService(
            ApplicationRepository a,
            ApplicantProfileRepository p,
            CareerMaterialRepository m,
            MaterialContentVerificationService i,
            FormObservationSnapshotRepository s,
            ObservedMaterialRequirementRepository r,
            ApplicationLockGuard l,
            JdbcTemplate j,
            ApplicationEventPublisher e) {
        applications = a;
        profiles = p;
        materials = m;
        integrity = i;
        snapshots = s;
        requirements = r;
        locks = l;
        jdbc = j;
        events = e;
    }

    @org.springframework.beans.factory.annotation.Autowired private ResumeRoutingService routing;

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private com.chengukargbo.careeros.humanreview.HumanReviewService humans;

    private record Match(CareerMaterial material, int score) {}

    private Match match(Application application) {
        var profile = profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElse(null);
        if (profile == null || routing == null) {
            return null;
        }
        var job = application.getJobOpportunity();
        var employerFields = fields(application.getId());
        var candidates = new ArrayList<Match>();
        for (var material :
                materials.findByApplicantProfileIdOrderByActiveDescDisplayNameAscIdAsc(
                        profile.getId())) {
            if (!material.isActive()
                    || material.isApplicationScoped()
                    || material.getMaterialType() != CareerMaterial.MaterialType.RESUME) {
                continue;
            }
            if (!ResumeRouting.compatibleSeniority(
                    material.getTargetSeniority(), job.getPositionTitle())) {
                continue;
            }
            var approved = routing.approved(material);
            boolean legacy = approved == null;
            if (legacy) {
                if (routing.hasProfile(material.getId()) || material.getTargetJobFamily() == null) {
                    continue;
                }
                var family = material.getTargetJobFamily();
                var canonical = ResumeRouting.family(family, "");
                approved =
                        new ResumeRouting.Profile(
                                canonical.isEmpty() ? family : canonical,
                                List.of(),
                                List.of(),
                                List.of());
            }
            int score =
                    ResumeRouting.score(approved, job.getPositionTitle(), job.getJobDescription());
            if (score > 0 && issue(application.getId(), material, employerFields) == null) {
                int priority =
                        legacy
                                ? (profile.getDefaultResumeMaterial() != null
                                                && Objects.equals(
                                                        profile.getDefaultResumeMaterial().getId(),
                                                        material.getId())
                                        ? 1
                                        : 2)
                                : 10 + score;
                candidates.add(new Match(material, priority));
            }
        }
        candidates.sort(Comparator.comparingInt(Match::score).reversed());
        if (candidates.isEmpty()
                || candidates.size() > 1
                        && candidates.get(0).score() == candidates.get(1).score()) {
            return null;
        }
        return candidates.getFirst();
    }

    public record PreviewResume(String filename, boolean proposed) {}

    public PreviewResume previewResume(Application application) {
        var selected = application.getResumeMaterial();
        if (selected != null) {
            return issue(application.getId(), selected, fields(application.getId())) == null
                    ? new PreviewResume(selected.getOriginalFilename(), false)
                    : null;
        }
        var candidate = match(application);
        return candidate == null
                ? null
                : new PreviewResume(candidate.material().getOriginalFilename(), true);
    }

    @Transactional
    public void selectAutomatically(Long app) {
        var application =
                applications
                        .lockForMaterialSelectionById(app)
                        .orElseThrow(() -> new ApplicationNotFoundException(app));
        if (application.getResumeMaterial() != null
                || application.getApplicationDate() != null
                || !Set.of(ApplicationStatus.SAVED, ApplicationStatus.PREPARING)
                        .contains(application.getStatus())) {
            return;
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
            select exists(select 1 from preparation_approval_items i join preparation_approvals p on p.id=i.approval_id where p.application_id=? and i.material_id is not null)
                or exists(select 1 from preparation_execution_authorizations where application_id=?)
                or exists(select 1 from approved_material_plans p join application_preparation_sessions s on s.id=p.session_id where s.application_id=?)
                or exists(select 1 from submission_authorizations where application_id=?)
                or exists(select 1 from human_finalization_boundaries where application_id=?)
                or exists(select 1 from supervised_browser_sessions where application_id=? and ended_at is null)
            """,
                        Boolean.class,
                        app,
                        app,
                        app,
                        app,
                        app,
                        app))) {
            return;
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_execution_operations where application_id=?) or exists(select 1 from provider_upload_operations where application_id=?)",
                        Boolean.class,
                        app,
                        app))) {
            return;
        }
        try {
            locks.requireMaterialChange(app);
        } catch (BusinessValidationException blocked) {
            return;
        }
        var match = match(application);
        if (match == null) {
            return;
        }
        var job = application.getJobOpportunity();
        var family = ResumeRouting.family(job.getPositionTitle(), job.getJobDescription());
        application.selectResumeMaterial(match.material());
        applications.saveAndFlush(application);
        jdbc.update(
                """
            insert into application_resume_selection_events(application_id, previous_material_id, selected_material_id, selection_reason)
            values (?, null, ?, ?)
            """,
                app,
                match.material().getId(),
                "Automatic résumé match for "
                        + job.getPositionTitle()
                        + (family.isBlank() ? " using an approved title" : " in " + family));
        if (humans != null) {
            humans.resolveAutomaticResumeSelection(app);
        }
        events.publishEvent(PreparationReadinessChanged.application(app));
    }

    public boolean selectionNeeded(Long app) {
        boolean field =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from applications a join application_preparation_sessions s on s.application_id=a.id join form_observation_snapshots f on f.preparation_session_id=s.id join observed_material_requirements m on m.snapshot_id=f.id where a.id=? and a.status in ('SAVED','PREPARING') and a.application_date is null and m.material_type='RESUME' and s.id=(select max(id) from application_preparation_sessions where application_id=a.id))",
                                Boolean.class,
                                app));
        return field && !current(app).ready();
    }

    @Transactional
    public Packet resolve(Long app) {
        selectAutomatically(app);
        return current(app);
    }

    private List<ObservedMaterialRequirement> fields(Long app) {
        return snapshots
                .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app)
                .map(
                        s ->
                                requirements
                                        .findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(
                                                s.getId())
                                        .stream()
                                        .filter(
                                                r ->
                                                        r.getMaterialType()
                                                                == PreparationEnums.MaterialType
                                                                        .RESUME)
                                        .toList())
                .orElse(List.of());
    }

    public Packet current(Long app) {
        Application application =
                applications.findById(app).orElseThrow(() -> new ApplicationNotFoundException(app));
        var profile =
                profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Applicant profile is missing"));
        Long selected =
                application.getResumeMaterial() == null
                        ? null
                        : application.getResumeMaterial().getId();
        var fields = fields(app);
        var choices =
                materials
                        .findByApplicantProfileIdOrderByActiveDescDisplayNameAscIdAsc(
                                profile.getId())
                        .stream()
                        .filter(m -> m.getMaterialType() == CareerMaterial.MaterialType.RESUME)
                        .filter(m -> m.isActive() || Objects.equals(selected, m.getId()))
                        .map(
                                m -> {
                                    String issue = issue(app, m, fields);
                                    return new Choice(
                                            m.getId(),
                                            m.getOriginalFilename(),
                                            m.getMimeType(),
                                            m.getFileSize(),
                                            "Applicant-provided résumé",
                                            m.getCreatedAt(),
                                            Objects.equals(selected, m.getId()),
                                            issue == null,
                                            issue);
                                })
                        .toList();
        String accepts =
                fields.stream()
                        .map(ObservedMaterialRequirement::getAcceptTypes)
                        .filter(Objects::nonNull)
                        .filter(v -> !v.isBlank())
                        .distinct()
                        .reduce((a, b) -> a + "; " + b)
                        .orElse(
                                "PDF or DOCX (CareerOS library formats; employer restrictions not recorded)");
        return new Packet(
                app,
                selected,
                choices.stream().anyMatch(c -> c.selected() && c.eligible()),
                accepts,
                null,
                choices);
    }

    private String issue(Long app, CareerMaterial m, List<ObservedMaterialRequirement> fields) {
        if (!m.isActive() || m.getDeletedAt() != null) {
            return "Résumé is archived or deleted.";
        }
        if (m.getApplication() != null && !Objects.equals(app, m.getApplication().getId())) {
            return "Résumé belongs to another application.";
        }
        if (!Set.of(
                        "application/pdf",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                .contains(m.getMimeType())) {
            return "Unsupported résumé format.";
        }
        if (fields.stream()
                .anyMatch(
                        f ->
                                !MaterialFileCompatibility.accepts(
                                        f.getAcceptTypes(),
                                        m.getOriginalFilename(),
                                        m.getMimeType()))) {
            return "File format does not meet the employer's résumé field requirements.";
        }
        var verified =
                integrity.verify(
                        new MaterialContentVerificationService.Expected(
                                m.getId(),
                                m.getStorageKey(),
                                m.getFileSize(),
                                m.getContentSha256()));
        return verified.verified()
                ? null
                : "Stored résumé integrity could not be verified (" + verified.status() + ").";
    }

    @Transactional
    public Packet select(Long app, Select request) {
        var application =
                applications
                        .lockForMaterialSelectionById(app)
                        .orElseThrow(() -> new ApplicationNotFoundException(app));
        locks.requireMaterialChange(app);
        if (application.getStatus() != ApplicationStatus.SAVED
                && application.getStatus() != ApplicationStatus.PREPARING) {
            throw new BusinessValidationException(
                    "This application no longer accepts preparation material changes");
        }
        Long previous =
                application.getResumeMaterial() == null
                        ? null
                        : application.getResumeMaterial().getId();
        if (!Objects.equals(previous, request.expectedMaterialId())) {
            throw new BusinessValidationException(
                    "Résumé selection changed. Refresh before confirming.");
        }
        if (!request.confirmed()) {
            throw new BusinessValidationException("Confirm the résumé selection first");
        }
        var choice =
                current(app).choices().stream()
                        .filter(c -> Objects.equals(c.id(), request.materialId()))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Résumé is not available for this applicant"));
        if (!choice.eligible()) {
            throw new BusinessValidationException(choice.issue());
        }
        if (!Objects.equals(previous, request.materialId())) {
            application.selectResumeMaterial(
                    materials.findById(request.materialId()).orElseThrow());
            applications.saveAndFlush(application);
            jdbc.update(
                    "insert into application_resume_selection_events(application_id,previous_material_id,selected_material_id) values(?,?,?)",
                    app,
                    previous,
                    request.materialId());
            events.publishEvent(PreparationReadinessChanged.application(app));
        }
        return current(app);
    }
}

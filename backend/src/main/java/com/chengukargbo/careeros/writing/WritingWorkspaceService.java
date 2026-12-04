package com.chengukargbo.careeros.writing;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.*;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.profile.*;

import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.*;

@Service
@Transactional
public class WritingWorkspaceService {
    private com.chengukargbo.careeros.intelligence.WritingIntelligenceService intelligence;
    private CurrentWritingEvidenceService currentEvidence;
    private com.chengukargbo.careeros.preparation.PreparationAuthorityService authority;

    @org.springframework.beans.factory.annotation.Autowired
    void authority(com.chengukargbo.careeros.preparation.PreparationAuthorityService value) {
        authority = value;
    }

    private ApplicationCoverLetterSelectionService selections;

    @org.springframework.beans.factory.annotation.Autowired
    void setSelections(ApplicationCoverLetterSelectionService value) {
        selections = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public void setCurrentEvidence(
            @org.springframework.context.annotation.Lazy CurrentWritingEvidenceService value) {
        currentEvidence = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public void setIntelligence(
            com.chengukargbo.careeros.intelligence.WritingIntelligenceService value) {
        intelligence = value;
    }

    private com.chengukargbo.careeros.narratives.ApplicationWritingPolicyService employerPolicies;
    private org.springframework.jdbc.core.JdbcTemplate journal;

    @org.springframework.beans.factory.annotation.Autowired
    void delegatedPolicies(
            com.chengukargbo.careeros.narratives.ApplicationWritingPolicyService policies,
            org.springframework.jdbc.core.JdbcTemplate jdbc) {
        employerPolicies = policies;
        journal = jdbc;
    }

    public record DelegatedCompletion(
            boolean completed, String reason, Long revisionId, Long artifactId, String sha256) {}

    /** Invoked only by the existing batch service after validating its live, explicit writing delegation. */
    public DelegatedCompletion completeDelegated(
            Long app,
            Long contentId,
            Runnable revalidate,
            java.util.function.Consumer<String> audit) {
        revalidate.run();
        var owner = owned(app, contentId);
        var prior = current(owner);
        var policy = employerPolicies.resolve(app, null).policy();
        if (owner.getAiPolicy() == WritingContent.AiPolicy.AI_PROHIBITED
                || !Set.of(
                                com.chengukargbo.careeros.narratives.ApplicationWritingSemantics
                                        .EmployerWritingPolicy.AI_ALLOWED,
                                com.chengukargbo.careeros.narratives.ApplicationWritingSemantics
                                        .EmployerWritingPolicy.AI_ASSISTANCE_ALLOWED)
                        .contains(policy)) {
            return new DelegatedCompletion(
                    false,
                    "Review writing: the employer's permission for automatic writing is not verified.",
                    null,
                    null,
                    null);
        }
        if (prior.getGenerationEvidenceJson() == null
                || !prior.getGenerationEvidenceJson().contains("SYSTEM_TEMPLATE")) {
            return new DelegatedCompletion(
                    false,
                    "Your existing writing is preserved. Review it before using a new document.",
                    null,
                    null,
                    null);
        }
        var application = applications.findById(app).orElseThrow();
        var job = application.getJobOpportunity();
        boolean verified =
                journal.queryForObject(
                        "select exists(select 1 from job_context_observations where application_id=? and source_title=? and regexp_replace(posting_url,'/application/?$','')=regexp_replace(?,'/application/?$','') and full_text is not null)",
                        Boolean.class,
                        app,
                        job.getPositionTitle(),
                        job.getApplicationUrl());
        if (!verified) {
            return new DelegatedCompletion(
                    false,
                    "Verify the employer and job description before automatic writing.",
                    null,
                    null,
                    null);
        }
        if (intelligence == null || !intelligence.available()) {
            return new DelegatedCompletion(
                    false,
                    "Assisted writing is unavailable. Review writing or restore the configured provider.",
                    null,
                    null,
                    null);
        }
        var selected = selections.current(app, "*/*", HumanCoverLetterService.MAXIMUM_BYTES);
        if (selected != null && selected.selected()) {
            return new DelegatedCompletion(
                    false,
                    "Your existing selected document is preserved. Review materials before replacing it.",
                    null,
                    null,
                    null);
        }
        var packet =
                intelligence.evidenceRequest(
                        app,
                        owner.getInstruction(),
                        "DOCUMENT",
                        com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider
                                .Capability.COVER_LETTER_WRITER,
                        null,
                        null);
        var profile = profile();
        String name = (profile.getFirstName() + " " + profile.getLastName()).trim();
        if (DelegatedWritingValidation.requiresPersonalReview(packet.preferences())) {
            return new DelegatedCompletion(
                    false, "Your writing instructions require personal review.", null, null, null);
        }
        // Generation and factual checks are the existing writing pipeline; no basic draft or
        // provider fallback.
        try {
            generateDraft(app, contentId);
        } catch (
                com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.Failure
                        unavailable) {
            return new DelegatedCompletion(false, unavailable.getMessage(), null, null, null);
        }
        var revision = current(owner);
        var draft =
                json.readValue(
                        revision.getGenerationEvidenceJson(),
                        com.chengukargbo.careeros.intelligence.WritingIntelligenceService.Draft
                                .class);
        try {
            DelegatedWritingValidation.requireSupported(
                    draft,
                    intelligence.evidenceRequest(
                            app,
                            owner.getInstruction(),
                            "DOCUMENT",
                            com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider
                                    .Capability.COVER_LETTER_WRITER,
                            null,
                            null),
                    name);
            var checked = check(app, contentId);
            if (!checked.checks().isEmpty()) {
                return new DelegatedCompletion(
                        false,
                        "The draft needs writing review before automatic document selection.",
                        revision.getId(),
                        null,
                        null);
            }
            currentEvidence.requireDraftSupport(app, contentId);
            revalidate.run();
        } catch (BusinessValidationException review) {
            return new DelegatedCompletion(
                    false, review.getMessage(), revision.getId(), null, null);
        }
        approve(app, contentId, revision.getId());
        journal.update(
                "update writing_intelligence_runs set status='SYSTEM_APPROVED_DELEGATED' where id=? and application_id=?",
                draft.runId(),
                app);
        audit.accept(
                json.writeValueAsString(
                        Map.of(
                                "approvalSource",
                                "SYSTEM_DELEGATED",
                                "applicationId",
                                app,
                                "writingContentId",
                                contentId,
                                "revisionId",
                                revision.getId(),
                                "writingRunId",
                                draft.runId(),
                                "policy",
                                policy.name())));
        var rendered = generate(app, contentId, WritingArtifact.Format.PDF);
        revalidate.run();
        var artifact =
                rendered.artifacts().stream()
                        .filter(a -> a.format().equals("PDF"))
                        .findFirst()
                        .orElseThrow();
        select(app, contentId, artifact.id());
        audit.accept(
                json.writeValueAsString(
                        Map.of(
                                "approvalSource",
                                "SYSTEM_DELEGATED",
                                "applicationId",
                                app,
                                "revisionId",
                                revision.getId(),
                                "artifactId",
                                artifact.id(),
                                "sha256",
                                artifact.sha256())));
        return new DelegatedCompletion(
                true,
                "Permitted writing was validated and selected under delegated application authority.",
                revision.getId(),
                artifact.id(),
                artifact.sha256());
    }

    private String approvalSource(WritingRevision revision) {
        if (revision.getApprovedAt() == null) {
            return "UNAPPROVED";
        }
        return journal != null
                        && Boolean.TRUE.equals(
                                journal.queryForObject(
                                        "select exists(select 1 from application_batch_events where event_type='ITEM_WRITING_SYSTEM_APPROVAL' and (safe_message::jsonb->>'revisionId')=?)",
                                        Boolean.class,
                                        revision.getId().toString()))
                ? "SYSTEM_DELEGATED"
                : "APPLICANT_APPROVAL";
    }

    private WritingRevision.Authorship editedAuthorship(WritingRevision prior) {
        return switch (prior.getAuthorship()) {
            case AI_GENERATED, AI_GENERATED_USER_EDITED, AI_ASSISTED ->
                    WritingRevision.Authorship.AI_GENERATED_USER_EDITED;
            case USER_AUTHORED -> WritingRevision.Authorship.USER_AUTHORED;
            default -> WritingRevision.Authorship.USER_EDITED;
        };
    }

    public Workspace basicDraft(Long app, Long contentId) {
        if (authority != null) {
            authority.requireEligible(app);
        }
        WritingContent owner = owned(app, contentId);
        requireEmployerWritingPermission(app);
        if (owner.getAiPolicy() == WritingContent.AiPolicy.AI_PROHIBITED) {
            throw invalid("AI-authored writing is not permitted for this request");
        }
        var draft = generated.draftWithEvidence(app, owner.getInstruction());
        var prior = current(owner);
        var next =
                new WritingRevision(
                        owner,
                        prior.getNumber() + 1,
                        prior.getId(),
                        null,
                        draft.text(),
                        WritingRevision.Authorship.AI_GENERATED);
        next.captureGenerationEvidence(json.writeValueAsString(draft));
        supersede(prior);
        revisions.save(next);
        return view(owner);
    }

    public record Sample(Long id, String title, List<String> archetypes, String content) {}

    public record Artifact(
            Long id,
            String format,
            String filename,
            String mimeType,
            long bytes,
            String sha256,
            boolean selected) {}

    public record Check(String key, String category, String message, String state) {}

    public record Workspace(
            Long id,
            Long applicationId,
            Long taskId,
            String requirementId,
            String title,
            String employerInstruction,
            String aiPolicy,
            String requestType,
            boolean aiGenerationAvailable,
            Long revisionId,
            int revisionNumber,
            String content,
            String authorship,
            int words,
            int characters,
            List<SourceReferenceService.Reference> applicantFacts,
            List<SourceReferenceService.Reference> companyContext,
            List<SourceReferenceService.Reference> possibleStories,
            List<Sample> samples,
            List<Artifact> artifacts,
            List<Check> checks,
            String firstGeneratedDraft,
            List<String> generationProvenance,
            String firstGenerationEvidenceJson,
            String currentGenerationEvidenceJson,
            WritingRevisionProvenance.Source source,
            String revisionStatus,
            ApplicationCoverLetterSelectionService.Selection selectedCoverLetter,
            String approvalSource) {}

    public record Save(String content, Long revisionId) {}

    public record SampleRequest(String title, List<String> archetypes) {}

    public record Generate(String format) {}

    private final WritingContentRepository contents;
    private final WritingRevisionRepository revisions;
    private final WritingSampleRepository samples;
    private final WritingArtifactRepository artifacts;
    private final WritingCheckRepository checks;
    private final WritingInstructionClassifier classifier;
    private final WritingDocumentRenderer renderer;
    private final HumanReviewService reviews;
    private final SourceReferenceService sources;
    private final ApplicantProfileRepository profiles;
    private final ApplicationRepository applications;
    private final CareerMaterialRepository materials;
    private final CareerMaterialStorage storage;
    private final ObjectMapper json;
    private final GeneratedCoverLetterService generated;

    public WritingWorkspaceService(
            WritingContentRepository c,
            WritingRevisionRepository r,
            WritingSampleRepository s,
            WritingArtifactRepository a,
            WritingCheckRepository k,
            WritingInstructionClassifier classifier,
            WritingDocumentRenderer renderer,
            HumanReviewService reviews,
            SourceReferenceService sources,
            ApplicantProfileRepository profiles,
            ApplicationRepository applications,
            CareerMaterialRepository materials,
            CareerMaterialStorage storage,
            ObjectMapper json,
            GeneratedCoverLetterService generated) {
        contents = c;
        revisions = r;
        samples = s;
        artifacts = a;
        checks = k;
        this.classifier = classifier;
        this.renderer = renderer;
        this.reviews = reviews;
        this.sources = sources;
        this.profiles = profiles;
        this.applications = applications;
        this.materials = materials;
        this.storage = storage;
        this.json = json;
        this.generated = generated;
    }

    public Workspace open(Long app, Long taskId) {
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> invalid("Application not found"));
        HumanReviewService.TaskView task =
                reviews.writingTasks(app).stream()
                        .filter(t -> Objects.equals(t.id(), taskId))
                        .findFirst()
                        .orElseThrow(() -> invalid("Writing task is no longer current"));
        String instruction = task.explanation();
        var classification = classifier.classify(instruction);
        String requirement =
                HumanReviewService.OPTIONAL_COVER_LETTER_CONTROL.equals(task.externalControlId())
                        ? HumanReviewService.COVER_LETTER_WRITING_CONTROL
                        : Objects.toString(task.externalControlId(), "TASK:" + taskId);
        WritingContent owner =
                contents.findByApplicationIdAndRequirementId(app, requirement)
                        .orElseGet(
                                () ->
                                        contents.save(
                                                new WritingContent(
                                                        app,
                                                        taskId,
                                                        requirement,
                                                        title(instruction),
                                                        instruction,
                                                        classification.policy(),
                                                        classification.requestType())));
        if (revisions.findFirstByWritingContent_IdOrderByNumberDesc(owner.getId()).isEmpty()) {
            var initial =
                    new WritingRevision(
                            owner,
                            1,
                            null,
                            null,
                            classification.policy() == WritingContent.AiPolicy.AI_PROHIBITED
                                    ? ""
                                    : scaffold(classification.requestType()),
                            classification.policy() == WritingContent.AiPolicy.AI_PROHIBITED
                                    ? WritingRevision.Authorship.USER_AUTHORED
                                    : WritingRevision.Authorship.USER);
            if (classification.policy() != WritingContent.AiPolicy.AI_PROHIBITED) {
                initial.captureGenerationEvidence("{\"origin\":\"SYSTEM_TEMPLATE\",\"version\":1}");
            }
            revisions.save(initial);
        }
        return view(owner);
    }

    private void requireEmployerWritingPermission(Long app) {
        if (employerPolicies != null
                && employerPolicies.resolve(app, null).policy()
                        == com.chengukargbo.careeros.narratives.ApplicationWritingSemantics
                                .EmployerWritingPolicy.USER_AUTHORED_REQUIRED) {
            throw invalid("Employer policy requires you to write this document yourself.");
        }
    }

    public Workspace get(Long app, Long contentId) {
        return view(owned(app, contentId));
    }

    private void supersede(WritingRevision prior) {
        prior.supersede();
        artifacts
                .findByRevision_WritingContent_IdOrderByIdDesc(prior.getWritingContent().getId())
                .forEach(WritingArtifact::deselect);
    }

    public Workspace saveVersioned(Long app, Long contentId, String body, Long expected) {
        WritingContent owner =
                contents.lockOwned(app, contentId)
                        .orElseThrow(() -> invalid("Writing workspace not found"));
        if (!Objects.equals(current(owner).getId(), expected)) {
            throw invalid(
                    "The writing revision changed. Your unsaved text is retained in the editor; reload the current revision before saving");
        }
        return save(app, contentId, body);
    }

    public Workspace freshDraft(Long app, Long contentId) {
        WritingContent owner = owned(app, contentId);
        requireEmployerWritingPermission(app);
        if (owner.getAiPolicy() == WritingContent.AiPolicy.AI_PROHIBITED) {
            throw invalid("AI-authored writing is not permitted for this request");
        }
        if (intelligence == null) {
            throw invalid("Assisted generation is unavailable; no basic draft was substituted");
        }
        var draft = intelligence.freshCoverLetter(app, owner.getInstruction(), null);
        WritingRevision prior = current(owner);
        var revision =
                new WritingRevision(
                        owner,
                        prior.getNumber() + 1,
                        prior.getId(),
                        null,
                        draft.text(),
                        WritingRevision.Authorship.AI_GENERATED);
        revision.captureGenerationEvidence(json.writeValueAsString(draft));
        supersede(prior);
        revisions.save(revision);
        return view(owner);
    }

    /** Wording approval is deliberately separate from rendering, selection and provider authority. */
    public Workspace approve(Long app, Long contentId, Long revisionId) {
        if (authority != null) {
            authority.requireEligible(app);
        }
        WritingContent owner = owned(app, contentId);
        WritingRevision revision = current(owner);
        if (!Objects.equals(revision.getId(), revisionId)) {
            throw invalid(
                    "The writing revision changed. Review the current revision before approving it");
        }
        WritingApprovalPolicy.eligible(revision);
        if (revision.getContent().isBlank()) {
            throw invalid("Write the document before approving it");
        }
        if (revisions.findByWritingContent_IdOrderByNumberDesc(contentId).stream()
                .anyMatch(
                        r ->
                                r.getGenerationEvidenceJson() != null
                                        && r.getGenerationEvidenceJson()
                                                .contains("evidencePacket"))) {
            currentEvidence.requireDraftSupport(app, contentId);
        }
        revision.approve();
        return view(owner);
    }

    public Workspace applicantDraft(Long app, Long contentId, Long revisionId) {
        WritingContent owner = owned(app, contentId);
        WritingRevision prior = current(owner);
        if (!Objects.equals(prior.getId(), revisionId)) {
            throw invalid("The writing revision changed. Review it before starting a new version");
        }
        supersede(prior);
        revisions.save(
                new WritingRevision(
                        owner,
                        prior.getNumber() + 1,
                        prior.getId(),
                        null,
                        "",
                        WritingRevision.Authorship.USER_AUTHORED));
        return view(owner);
    }

    public Workspace save(Long app, Long contentId, String body) {
        WritingContent owner = owned(app, contentId);
        if (body == null) {
            throw invalid("Writing content is required");
        }
        WritingRevision prior = current(owner);
        if (Objects.equals(prior.getContent(), body)) {
            return view(owner);
        }
        supersede(prior);
        revisions.save(
                new WritingRevision(
                        owner,
                        prior.getNumber() + 1,
                        prior.getId(),
                        null,
                        body,
                        editedAuthorship(prior)));
        return view(owner);
    }

    public Workspace saveSemanticSuggestion(
            Long app,
            Long contentId,
            String body,
            String provider,
            String model,
            Long suggestionId) {
        WritingContent owner = owned(app, contentId);
        WritingRevision prior = current(owner);
        if (owner.getAiPolicy() == WritingContent.AiPolicy.AI_PROHIBITED) {
            throw invalid(
                    "This employer requires applicant-written responses. Assisted passage replacements are unavailable.");
        }
        if (Set.of(
                        WritingRevision.Authorship.AI_GENERATED,
                        WritingRevision.Authorship.AI_GENERATED_USER_EDITED,
                        WritingRevision.Authorship.AI_ASSISTED)
                .contains(prior.getAuthorship())) {
            return save(app, contentId, body);
        }
        if (Objects.equals(prior.getContent(), body)) {
            return view(owner);
        }
        var next =
                new WritingRevision(
                        owner,
                        prior.getNumber() + 1,
                        prior.getId(),
                        null,
                        body,
                        WritingRevision.Authorship.AI_ASSISTED);
        next.captureGenerationEvidence(
                json.writeValueAsString(
                        Map.of(
                                "provider",
                                provider,
                                "model",
                                model,
                                "semanticSuggestionId",
                                suggestionId,
                                "sourceRevisionId",
                                prior.getId(),
                                "scope",
                                "USER_CHOSEN_PASSAGE_SUGGESTION")));
        supersede(prior);
        revisions.save(next);
        return view(owner);
    }

    public Workspace useSample(Long app, Long contentId, Long sampleId) {
        WritingContent owner = owned(app, contentId);
        if (owner.getAiPolicy() == WritingContent.AiPolicy.AI_PROHIBITED) {
            throw invalid(
                    "Personally authored writing is required; copying a sample is not permitted for this response");
        }
        WritingSample sample =
                samples.findById(sampleId)
                        .filter(WritingSample::isApproved)
                        .orElseThrow(() -> invalid("Writing sample is unavailable"));
        WritingRevision prior = current(owner);
        supersede(prior);
        revisions.save(
                new WritingRevision(
                        owner,
                        prior.getNumber() + 1,
                        prior.getId(),
                        sampleId,
                        sample.getRevision().getContent(),
                        WritingRevision.Authorship.IMPORTED));
        return view(owner);
    }

    public Workspace generateDraft(Long app, Long contentId) {
        WritingContent owner = owned(app, contentId);
        requireEmployerWritingPermission(app);
        if (owner.getAiPolicy() == WritingContent.AiPolicy.AI_PROHIBITED) {
            throw invalid("AI-authored writing is not permitted for this request");
        }
        if (intelligence == null) {
            throw invalid("Assisted generation is unavailable; no basic draft was substituted");
        }
        var draft = intelligence.coverLetter(app, owner.getInstruction(), null);
        WritingRevision prior = current(owner);
        var revision =
                new WritingRevision(
                        owner,
                        prior.getNumber() + 1,
                        prior.getId(),
                        null,
                        draft.text(),
                        WritingRevision.Authorship.AI_GENERATED);
        revision.captureGenerationEvidence(json.writeValueAsString(draft));
        supersede(prior);
        revisions.save(revision);
        return view(owner);
    }

    public Workspace approveSample(Long app, Long contentId, SampleRequest request) {
        WritingContent owner = owned(app, contentId);
        WritingRevision revision = current(owner);
        samples.save(
                new WritingSample(
                        revision,
                        blank(request.title()) ? owner.getTitle() : request.title().trim(),
                        String.join(
                                ",", Objects.requireNonNullElse(request.archetypes(), List.of()))));
        return view(owner);
    }

    public Workspace check(Long app, Long contentId) {
        WritingContent owner = owned(app, contentId);
        WritingRevision revision = current(owner);
        List<WritingCheck> old =
                checks.findByRevision_WritingContent_IdOrderByIdAsc(owner.getId()).stream()
                        .filter(c -> c.getState() != WritingCheck.State.RESOLVED)
                        .toList();
        old.forEach(WritingCheck::resolved);
        for (var warning : inspect(revision.getContent(), owner.getRequestType())) {
            var value =
                    new WritingCheck(
                            revision, warning.key(), warning.category(), warning.message());
            if (old.stream().anyMatch(o -> o.getKey().equals(warning.key()))) {
                value.rechecked();
            }
            checks.save(value);
        }
        return view(owner);
    }

    public Workspace generate(Long app, Long contentId, WritingArtifact.Format format) {
        if (authority != null) {
            authority.requireEligible(app);
        }
        WritingContent owner = owned(app, contentId);
        WritingRevision revision = current(owner);
        if (revision.getContent().isBlank()) {
            throw invalid("Write the document before generating it");
        }
        WritingApprovalPolicy.render(revision);
        if (artifacts.findByRevision_IdAndFormat(revision.getId(), format).isPresent()) {
            return view(owner);
        }
        ApplicantProfile profile = profile();
        WritingDocumentRenderer.Result rendered =
                renderer.render(revision.getContent(), format, 5_242_880);
        String sha = sha(rendered.bytes()),
                filename = filename(profile, owner, rendered.extension());
        String key = null;
        try {
            key = storage.store(new ByteArrayInputStream(rendered.bytes()));
            String lineage =
                    json.writeValueAsString(
                            Map.of(
                                    "applicationId",
                                    app,
                                    "writingContentId",
                                    owner.getId(),
                                    "writingRevisionId",
                                    revision.getId(),
                                    "authorship",
                                    revision.getAuthorship().name(),
                                    "format",
                                    format.name(),
                                    "rendererVersion",
                                    rendered.version(),
                                    "approvalSource",
                                    approvalSource(revision),
                                    "sha256",
                                    sha,
                                    "generatedAt",
                                    OffsetDateTime.now().toString()));
            CareerMaterial material =
                    materials.saveAndFlush(
                            CareerMaterial.userWritingArtifact(
                                    profile,
                                    applications.findById(app).orElseThrow(),
                                    filename,
                                    rendered.mime(),
                                    key,
                                    rendered.bytes(),
                                    sha,
                                    lineage,
                                    revision.getContent()));
            artifacts.save(
                    new WritingArtifact(
                            revision,
                            material,
                            format,
                            filename,
                            rendered.mime(),
                            rendered.bytes().length,
                            sha,
                            rendered.version()));
            return view(owner);
        } catch (Exception e) {
            if (key != null) {
                try {
                    storage.delete(key);
                } catch (IOException ignored) {
                }
            }
            if (e instanceof BusinessValidationException b) {
                throw b;
            }
            throw invalid("Writing artifact could not be stored");
        }
    }

    public Workspace select(Long app, Long contentId, Long artifactId) {
        return select(app, contentId, artifactId, null, false);
    }

    public Workspace select(
            Long app, Long contentId, Long artifactId, Long replaceMaterialId, boolean confirmed) {
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> invalid("Application not found"));
        WritingContent owner =
                contents.lockOwned(app, contentId)
                        .orElseThrow(() -> invalid("Writing workspace not found"));
        WritingArtifact chosen =
                artifacts
                        .findByIdAndRevision_WritingContent_ApplicationId(artifactId, app)
                        .filter(
                                a ->
                                        Objects.equals(
                                                a.getRevision().getWritingContent().getId(),
                                                owner.getId()))
                        .orElseThrow(
                                () ->
                                        invalid(
                                                "Writing artifact is unavailable for this workspace"));
        WritingApprovalPolicy.select(current(owner), chosen.getRevision());
        if (selections != null) {
            selections.requireReplacementConsent(
                    app, chosen.getMaterial().getId(), replaceMaterialId, confirmed);
        }
        for (var artifact :
                artifacts.findByRevision_WritingContent_ApplicationIdOrderByIdDesc(app)) {
            if (!Objects.equals(artifact.getId(), chosen.getId())) {
                artifact.deselect();
            }
        }
        artifacts.flush();
        chosen.select();
        for (var material :
                materials.findByApplication_IdAndMaterialTypeOrderByGenerationVersionDescIdDesc(
                        app, CareerMaterial.MaterialType.COVER_LETTER)) {
            if (!Objects.equals(material.getId(), chosen.getMaterial().getId())) {
                material.deactivate();
            }
        }
        return view(owner);
    }

    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> download(Long app, Long artifactId) {
        return download(app, null, artifactId);
    }

    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> download(Long app, Long contentId, Long artifactId) {
        if (app == null
                || artifactId == null
                || app <= 0
                || artifactId <= 0
                || (contentId != null && contentId <= 0)) {
            throw downloadError(HttpStatus.NOT_FOUND, "Writing artifact is unavailable");
        }
        WritingArtifact artifact =
                artifacts
                        .findByIdAndRevision_WritingContent_ApplicationId(artifactId, app)
                        .filter(
                                a ->
                                        contentId == null
                                                || Objects.equals(
                                                        a.getRevision().getWritingContent().getId(),
                                                        contentId))
                        .orElseThrow(
                                () ->
                                        downloadError(
                                                HttpStatus.NOT_FOUND,
                                                "Writing artifact is unavailable"));
        String ext = artifact.getFormat() == WritingArtifact.Format.PDF ? "pdf" : "docx";
        String mime =
                artifact.getFormat() == WritingArtifact.Format.PDF
                        ? CoverLetterArtifactRenderer.PDF
                        : CoverLetterArtifactRenderer.DOCX;
        if (!mime.equals(artifact.getMime())) {
            throw downloadError(
                    HttpStatus.INTERNAL_SERVER_ERROR, "Writing artifact metadata is inconsistent");
        }
        try (var stored = storage.read(artifact.getMaterial().getStorageKey())) {
            byte[] bytes = stored.content().readAllBytes();
            if (bytes.length != artifact.getBytes() || !sha(bytes).equals(artifact.getSha256())) {
                throw downloadError(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "Writing artifact integrity check failed");
            }
            ApplicantProfile p = artifact.getMaterial().getApplicantProfile();
            String employer =
                    applications
                            .findById(app)
                            .orElseThrow(
                                    () ->
                                            downloadError(
                                                    HttpStatus.NOT_FOUND,
                                                    "Writing artifact is unavailable"))
                            .getJobOpportunity()
                            .getCompany()
                            .getName();
            String filename =
                    WritingDocumentFilename.name(
                            p.getFirstName() + " " + p.getLastName(),
                            employer,
                            artifact.getRevision().getWritingContent().getTitle(),
                            ext,
                            null);
            return ResponseEntity.ok()
                    .header(
                            HttpHeaders.CONTENT_DISPOSITION,
                            ContentDisposition.attachment()
                                    .filename(filename, StandardCharsets.UTF_8)
                                    .build()
                                    .toString())
                    .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                    .header("X-Content-Type-Options", "nosniff")
                    .contentLength(bytes.length)
                    .contentType(MediaType.parseMediaType(mime))
                    .body(bytes);
        } catch (IOException e) {
            throw downloadError(
                    HttpStatus.INTERNAL_SERVER_ERROR, "Writing artifact could not be read");
        }
    }

    private org.springframework.web.server.ResponseStatusException downloadError(
            HttpStatus status, String message) {
        return new org.springframework.web.server.ResponseStatusException(status, message);
    }

    private Workspace view(WritingContent owner) {
        WritingRevision revision = current(owner);
        var history = revisions.findByWritingContent_IdOrderByNumberDesc(owner.getId());
        var provenance = WritingRevisionProvenance.resolve(revision, history, json);
        SourceReferenceService.Packet packet =
                owner.getTaskId() == null
                        ? null
                        : sources.get(owner.getApplicationId(), owner.getTaskId());
        List<SourceReferenceService.Reference> refs =
                packet == null ? List.of() : packet.references();
        var applicant =
                refs.stream()
                        .filter(
                                r ->
                                        r.kind().startsWith("RESUME")
                                                || r.kind().startsWith("APPLICANT"))
                        .toList();
        var company =
                refs.stream()
                        .filter(r -> r.kind().startsWith("COMPANY") || r.kind().startsWith("JOB"))
                        .toList();
        var stories =
                applicant.stream()
                        .filter(
                                r ->
                                        r.kind().contains("PROJECT")
                                                || r.text()
                                                        .toLowerCase(Locale.ROOT)
                                                        .contains("built")
                                                || r.text()
                                                        .toLowerCase(Locale.ROOT)
                                                        .contains("project"))
                        .toList();
        var sampleViews =
                samples.findByApprovedTrueOrderByCreatedAtDesc().stream()
                        .map(
                                s ->
                                        new Sample(
                                                s.getId(),
                                                s.getTitle(),
                                                split(s.getArchetypes()),
                                                s.getRevision().getContent()))
                        .toList();
        var artifactViews =
                artifacts.findByRevision_WritingContent_IdOrderByIdDesc(owner.getId()).stream()
                        .map(
                                a ->
                                        new Artifact(
                                                a.getId(),
                                                a.getFormat().name(),
                                                a.getFilename(),
                                                a.getMime(),
                                                a.getBytes(),
                                                a.getSha256(),
                                                a.isSelected()))
                        .toList();
        var checkViews =
                checks.findByRevision_WritingContent_IdOrderByIdAsc(owner.getId()).stream()
                        .filter(
                                c ->
                                        c.getState() != WritingCheck.State.RESOLVED
                                                && Objects.equals(
                                                        c.getRevision().getId(), revision.getId()))
                        .map(
                                c ->
                                        new Check(
                                                c.getKey(),
                                                c.getCategory().name(),
                                                c.getMessage(),
                                                c.getState().name()))
                        .toList();
        String body = revision.getContent();
        return new Workspace(
                owner.getId(),
                owner.getApplicationId(),
                owner.getTaskId(),
                owner.getRequirementId(),
                owner.getTitle(),
                owner.getInstruction(),
                owner.getAiPolicy().name(),
                owner.getRequestType().name(),
                owner.getAiPolicy() != WritingContent.AiPolicy.AI_PROHIBITED,
                revision.getId(),
                revision.getNumber(),
                body,
                revision.getAuthorship().name(),
                body.isBlank() ? 0 : body.trim().split("\\s+").length,
                body.length(),
                applicant,
                company,
                stories,
                sampleViews,
                artifactViews,
                checkViews,
                history.stream()
                        .filter(r -> r.getAuthorship() == WritingRevision.Authorship.AI_GENERATED)
                        .min(Comparator.comparingInt(WritingRevision::getNumber))
                        .map(WritingRevision::getContent)
                        .orElse(null),
                List.of(
                        "First generated revision is historical and retained unchanged",
                        "Style reuse requires an explicit separate decision; application approval is not style approval",
                        "Current generation evidence, model identity and validation outcomes are stored on each generated revision",
                        "Applicant review does not authorize provider upload or submission"),
                history.stream()
                        .filter(r -> r.getGenerationEvidenceJson() != null)
                        .min(Comparator.comparingInt(WritingRevision::getNumber))
                        .map(WritingRevision::getGenerationEvidenceJson)
                        .orElse(null),
                revision.getGenerationEvidenceJson(),
                provenance,
                revision.getStatus().name(),
                selections == null
                        ? null
                        : selections.current(
                                owner.getApplicationId(),
                                "*/*",
                                HumanCoverLetterService.MAXIMUM_BYTES),
                approvalSource(revision));
    }

    private record Warning(String key, WritingCheck.Category category, String message) {}

    private List<Warning> inspect(String body, WritingContent.RequestType type) {
        List<Warning> values = new ArrayList<>();
        if (type == WritingContent.RequestType.STANDARD_COVER_LETTER
                && !WritingReviewRules.substantiveBody(body)) {
            values.add(
                    new Warning(
                            "SUBSTANTIVE_BODY_REQUIRED",
                            WritingCheck.Category.READINESS,
                            "This template has no substantive body. Generate a draft, choose a basic draft, or write your own before final review."));
        }
        if (Pattern.compile("\\bteh\\b", Pattern.CASE_INSENSITIVE).matcher(body).find()) {
            values.add(
                    new Warning(
                            "SPELLING_TEH",
                            WritingCheck.Category.SPELLING,
                            "Possible spelling error: “teh”."));
        }
        if (Pattern.compile("\\b(\\w+)\\s+\\1\\b", Pattern.CASE_INSENSITIVE).matcher(body).find()) {
            values.add(
                    new Warning(
                            "REPEATED_WORD",
                            WritingCheck.Category.GRAMMAR,
                            "A word appears twice in succession."));
        }
        if (Pattern.compile("(?i)\\b(lorem ipsum|insert |todo|tbd|placeholder)\\b")
                .matcher(body)
                .find()) {
            values.add(
                    new Warning(
                            "PLACEHOLDER",
                            WritingCheck.Category.READINESS,
                            "The document contains possible placeholder text."));
        }
        long loves = Pattern.compile("(?i)\\bI love\\b").matcher(body).results().count();
        if (loves > 2) {
            values.add(
                    new Warning(
                            "REPEATED_I_LOVE",
                            WritingCheck.Category.STYLE,
                            "Style suggestion: “I love” appears " + loves + " times."));
        }
        if (Arrays.stream(body.split("[.!?]\\s+")).anyMatch(s -> s.length() > 220)) {
            values.add(
                    new Warning(
                            "LONG_SENTENCE",
                            WritingCheck.Category.STYLE,
                            "Style suggestion: review an unusually long sentence."));
        }
        for (var finding : WritingReviewRules.inspect(body)) {
            values.add(new Warning(finding.key(), WritingCheck.Category.STYLE, finding.message()));
        }
        return values;
    }

    private WritingContent owned(Long app, Long id) {
        return contents.findById(id)
                .filter(c -> Objects.equals(c.getApplicationId(), app))
                .orElseThrow(() -> invalid("Writing workspace not found"));
    }

    private WritingRevision current(WritingContent owner) {
        return revisions.findFirstByWritingContent_IdOrderByNumberDesc(owner.getId()).orElseThrow();
    }

    private ApplicantProfile profile() {
        ApplicantProfile p =
                profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .orElseThrow(() -> invalid("Applicant Profile is unavailable"));
        if (!p.isVerified()) {
            throw invalid("Applicant Profile must be verified");
        }
        return p;
    }

    private String scaffold(WritingContent.RequestType type) {
        if (type != WritingContent.RequestType.STANDARD_COVER_LETTER) {
            return "";
        }
        ApplicantProfile p = profile();
        String name = (p.getFirstName() + " " + p.getLastName()).trim(),
                portfolio = Objects.toString(p.getPortfolioUrl(), "").trim();
        return LocalDate.now().format(DateTimeFormatter.ofPattern("MMMM d, uuuu"))
                + "\n\nDear Hiring Manager,\n\n\n\nBest,\n"
                + name
                + (portfolio.isBlank() ? "" : "\n" + portfolio);
    }

    private String filename(ApplicantProfile p, WritingContent c, String ext) {
        return clean(p.getFirstName() + " " + p.getLastName() + " - " + c.getTitle()) + "." + ext;
    }

    private String title(String instruction) {
        return instruction.toLowerCase(Locale.ROOT).contains("cover letter")
                ? "Cover Letter"
                : "Application Writing";
    }

    private String clean(String v) {
        return v.replaceAll("[^A-Za-z0-9 ._-]", "").replaceAll("\\s+", " ").trim();
    }

    private String sha(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<String> split(String v) {
        return blank(v)
                ? List.of()
                : Arrays.stream(v.split(",")).map(String::trim).filter(x -> !x.isBlank()).toList();
    }

    private boolean blank(String v) {
        return v == null || v.isBlank();
    }

    private BusinessValidationException invalid(String m) {
        return new BusinessValidationException(m);
    }
}

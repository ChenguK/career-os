package com.chengukargbo.careeros.writing;

import static com.chengukargbo.careeros.intelligence.CurrentClaimValidator.*;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.intelligence.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;

/** Current authority projection and append-only revalidation. Never inference or a writing decision. */
@Service
public class CurrentWritingEvidenceService {
    public record Authority(
            Long materialId, String version, String checksum, Long extractionId, String state) {}

    public record DraftIssue(
            String passage,
            String status,
            String explanation,
            String context,
            String editOrigin,
            CompositeWritingEvidenceValidator.Support validation) {
        public DraftIssue(String passage, String status, String explanation) {
            this(passage, status, explanation, "", null, null);
        }
    }

    public record ClaimDiagnostic(
            String text,
            String normalizedClaim,
            String kind,
            String classification,
            String reason,
            int start,
            int end,
            Long sourceRevisionId,
            List<String> frameIds,
            String resolution) {}

    public record ProposalReview(
            String key,
            Long suggestionId,
            Long stepId,
            String category,
            String original,
            String anchoredOriginal,
            String replacement,
            String reason,
            String provider,
            String model,
            String generationState,
            String anchorState,
            String validationStatus,
            boolean actionable,
            List<Assessment> claims,
            List<String> evidence,
            String technicalRecord,
            CompositeWritingEvidenceValidator.Support resolvedSupport) {}

    public record PassageAction(
            String type,
            String issueId,
            Long applicationId,
            Long workspaceId,
            Long revisionId,
            Anchor anchor,
            String passage,
            String explanation,
            List<String> evidenceIds,
            String candidateKey,
            boolean targetedRepairWithheld,
            String context,
            List<ClaimDiagnostic> diagnostics,
            CompositeWritingEvidenceValidator.Support validation) {}

    public record Review(
            Long revisionId,
            Authority authority,
            String fingerprint,
            List<DraftIssue> draftIssues,
            List<ProposalReview> proposals,
            Long evidenceReviewId,
            List<PassageAction> passageActions,
            List<CompositeWritingEvidenceValidator.ScopedClaim> attributedClaims) {
        public Review(
                Long revisionId,
                Authority authority,
                String fingerprint,
                List<DraftIssue> draftIssues,
                List<ProposalReview> proposals) {
            this(
                    revisionId,
                    authority,
                    fingerprint,
                    draftIssues,
                    proposals,
                    null,
                    List.of(),
                    List.of());
        }

        public Review(
                Long revisionId,
                Authority authority,
                String fingerprint,
                List<DraftIssue> draftIssues,
                List<ProposalReview> proposals,
                Long evidenceReviewId) {
            this(
                    revisionId,
                    authority,
                    fingerprint,
                    draftIssues,
                    proposals,
                    evidenceReviewId,
                    List.of(),
                    List.of());
        }
    }

    public record HistoricalDraft(
            String key, int revisionNumber, String label, String text, boolean supersededFacts) {}

    public record Anchor(int start, int end, String state) {}

    private final WritingWorkspaceService workspaces;
    private final WritingIntelligenceService intelligence;
    private final CurrentClaimValidator validator;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final CompositeWritingEvidenceValidator composite;
    private final PartialWritingSuggestionSalvage salvage;

    public CurrentWritingEvidenceService(
            WritingWorkspaceService w,
            WritingIntelligenceService i,
            CurrentClaimValidator v,
            JdbcTemplate j,
            ObjectMapper o,
            CompositeWritingEvidenceValidator c,
            PartialWritingSuggestionSalvage s) {
        workspaces = w;
        intelligence = i;
        validator = v;
        jdbc = j;
        json = o;
        composite = c;
        salvage = s;
    }

    public Review get(Long app, Long content) {
        return evaluate(app, content, false);
    }

    @org.springframework.transaction.annotation.Transactional
    public synchronized Review recover(Long app, Long content) {
        return evaluate(app, content, true);
    }

    public void requireActionable(Long app, Long content, Long id) {
        var review = get(app, content);
        if (review.proposals().stream()
                .noneMatch(p -> Objects.equals(p.suggestionId(), id) && p.actionable())) {
            throw new BusinessValidationException(
                    "This suggestion is not currently supported and actionable. Review its current résumé evidence and validation first.");
        }
    }

    public void requireDraftSupport(Long app, Long content) {
        if (!get(app, content).draftIssues().isEmpty()) {
            throw new BusinessValidationException(
                    "Current factual-support issues require review and correction before wording approval. Earlier writing is preserved.");
        }
    }

    private Review evaluate(Long app, Long content, boolean persist) {
        var workspace = workspaces.get(app, content);
        var current =
                intelligence.evidenceRequest(
                        app,
                        workspace.employerInstruction(),
                        "PASSAGE_SUGGESTIONS",
                        Capability.SEMANTIC_WRITING_IMPROVEMENTS,
                        null,
                        null);
        var resume =
                current.evidence().stream()
                        .filter(e -> e.id().startsWith("RESUME:"))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Current résumé evidence is unavailable"));
        Long material = Long.valueOf(resume.id().split(":")[1]);
        var row =
                jdbc.queryForMap(
                        "SELECT m.version_label,m.content_sha256,(SELECT id FROM resume_extractions e WHERE e.career_material_id=m.id AND e.material_digest=m.content_sha256 AND e.extraction_status='CURRENT' ORDER BY id DESC LIMIT 1) extraction_id FROM career_materials m WHERE m.id=? AND m.active=true",
                        material);
        var authority =
                new Authority(
                        material,
                        (String) row.get("version_label"),
                        (String) row.get("content_sha256"),
                        (Long) row.get("extraction_id"),
                        "CURRENT_AUTHORITATIVE");
        List<ProposalReview> proposals = new ArrayList<>();
        List<Anchor> prior = new ArrayList<>();
        List<DraftIssue> issues = new ArrayList<>();
        if ("STANDARD_COVER_LETTER".equals(workspace.requestType())
                && !WritingReviewRules.substantiveBody(workspace.content())) {
            issues.add(
                    new DraftIssue(
                            workspace.content(),
                            "BODY_REQUIRED",
                            "This template needs a substantive cover-letter body before final review."));
        }
        Map<String, CompositeWritingEvidenceValidator.ScopedClaim> attributed =
                new LinkedHashMap<>();
        var steps =
                jdbc.queryForList(
                        "SELECT * FROM writing_intelligence_steps WHERE application_id=? AND output_json IS NOT NULL ORDER BY id DESC",
                        app);
        String fingerprint =
                digest(
                        CompositeWritingEvidenceValidator.VERSION
                                + PartialWritingSuggestionSalvage.VERSION
                                + workspace.aiPolicy()
                                + json.writeValueAsString(current)
                                + authority.checksum()
                                + json.writeValueAsString(
                                        steps.stream().map(s -> s.get("id")).toList()));
        Long journalId =
                jdbc
                        .query(
                                "SELECT id FROM writing_current_evidence_reviews WHERE writing_revision_id=? AND evidence_fingerprint=?",
                                (r, n) -> r.getLong(1),
                                workspace.revisionId(),
                                fingerprint)
                        .stream()
                        .findFirst()
                        .orElse(null);
        if (persist && journalId == null) {
            journalId =
                    jdbc.queryForObject(
                            "SELECT nextval(pg_get_serial_sequence('writing_current_evidence_reviews','id'))",
                            Long.class);
        }
        for (var step : steps) {
            Request historical = json.readValue((String) step.get("request_json"), Request.class);
            if ("FIRST_DRAFT".equals(step.get("purpose"))) {
                for (var old : historical.evidence()) {
                    var now = validator.currentSource(old, current.evidence());
                    if (now == null
                            || old.text().equals(now.text())
                            || !old.kind().equals("APPLICANT_EMPLOYMENT")) {
                        continue;
                    }
                    try {
                        String entity = json.readTree(old.text()).path("employer").asText();
                        for (String paragraph : workspace.content().split("\\n\\s*\\n")) {
                            if (!entity.isBlank()
                                    && paragraph
                                            .toLowerCase(Locale.ROOT)
                                            .contains(entity.toLowerCase(Locale.ROOT))) {
                                int start = workspace.content().indexOf(paragraph);
                                boolean unique =
                                        workspace.content().indexOf(paragraph, start + 1) < 0;
                                for (var claim :
                                        composite.attributedClaims(paragraph, current.evidence())) {
                                    attributed.putIfAbsent(
                                            paragraph + ":" + claim.start(),
                                            new CompositeWritingEvidenceValidator.ScopedClaim(
                                                    claim.text(),
                                                    claim.entity(),
                                                    unique ? start + claim.start() : -1,
                                                    unique ? start + claim.end() : -1,
                                                    claim.support()));
                                    if (claim.support().status() != Status.SUPPORTED
                                            && issues.stream()
                                                    .noneMatch(
                                                            d ->
                                                                    d.passage()
                                                                            .equals(
                                                                                    claim
                                                                                            .text()))) {
                                        String reason =
                                                claim.support().components().stream()
                                                        .filter(c -> c.status() != Status.SUPPORTED)
                                                        .map(
                                                                CompositeWritingEvidenceValidator
                                                                                .Component
                                                                        ::explanation)
                                                        .distinct()
                                                        .collect(
                                                                java.util.stream.Collectors.joining(
                                                                        " "));
                                        issues.add(
                                                new DraftIssue(
                                                        claim.text(),
                                                        claim.support().status().name(),
                                                        reason,
                                                        precedingSentence(
                                                                workspace.content(), claim.text()),
                                                        null,
                                                        claim.support()));
                                    }
                                }
                            }
                        }
                    } catch (Exception invalid) {
                        /* Unknown structure is never upgraded to support. */
                    }
                }
            }
            if (!"SEMANTIC_SUGGESTIONS".equals(step.get("purpose"))) {
                continue;
            }
            if (jdbc.queryForObject(
                            "SELECT count(*) FROM writing_semantic_requests r JOIN writing_revisions v ON v.id=r.writing_revision_id WHERE r.invocation_id=? AND v.writing_content_id=?",
                            Long.class,
                            step.get("invocation_id"),
                            content)
                    == 0) {
                continue;
            }
            Result result = json.readValue((String) step.get("output_json"), Result.class);
            SemanticWritingReviewService.Proposal[] saved;
            try {
                saved =
                        json.readValue(
                                result.text(), SemanticWritingReviewService.Proposal[].class);
            } catch (Exception notProposals) {
                continue;
            }
            int index = 0;
            for (var p : saved) {
                String key = "RECOVERED_" + step.get("id") + "_" + index++;
                Anchor anchor = anchor(workspace.content(), p.original());
                String anchored =
                        anchor.start() < 0
                                ? null
                                : workspace.content().substring(anchor.start(), anchor.end());
                List<Assessment> claims = new ArrayList<>();
                for (var claim : p.claims()) {
                    var old =
                            historical.evidence().stream()
                                    .filter(e -> e.id().equals(claim.evidenceId()))
                                    .findFirst()
                                    .orElse(null);
                    claims.add(validator.assess(claim.text(), old, current.evidence()));
                }
                if (p.claims().isEmpty()) {
                    claims.add(
                            new Assessment(
                                    p.replacement(),
                                    "UNDECLARED_CLAIM_COVERAGE",
                                    Status.UNVERIFIABLE,
                                    null,
                                    "This proposal supplied no claim-level support. Motivation, experience and readiness assertions cannot be certified by its unchanged wording or an empty claim list."));
                }
                CompositeWritingEvidenceValidator.Support resolvedSupport = null;
                for (String instruction : historical.revisionInstructions()) {
                    if (instruction.startsWith("TYPED_REPAIR_CONTEXT: ")) {
                        String failure = null;
                        try {
                            var repair =
                                    json.readValue(
                                            instruction.substring(
                                                    "TYPED_REPAIR_CONTEXT: ".length()),
                                            SemanticRepairContext.class);
                            var target =
                                    repair.targets().stream()
                                            .filter(t -> t.original().equals(p.original()))
                                            .findFirst()
                                            .orElse(null);
                            if (target == null
                                    || !target.repairMode().name().equals(p.repairMode())) {
                                failure =
                                        "This proposal did not match the explicitly requested current repair target and mode.";
                            }
                            resolvedSupport = composite.evaluate(p, current.evidence());
                            claims.clear();
                            for (var component : resolvedSupport.components()) {
                                claims.add(
                                        new Assessment(
                                                component.text(),
                                                component.kind(),
                                                component.status(),
                                                null,
                                                component.explanation()));
                            }
                            if (historical.preferences() != null
                                    && historical
                                            .preferences()
                                            .toLowerCase(Locale.ROOT)
                                            .contains("em dash")
                                    && p.replacement().contains("—")) {
                                failure = "This replacement violates your no-em-dash preference.";
                            }
                        } catch (Exception invalid) {
                            failure = "The saved repair constraints cannot be verified.";
                        }
                        if (failure != null) {
                            claims.add(
                                    new Assessment(
                                            p.replacement(),
                                            "REPAIR_CONTRACT",
                                            Status.UNVERIFIABLE,
                                            null,
                                            failure));
                        }
                    }
                }
                String uncovered = p.replacement();
                for (var claim : p.claims()) {
                    uncovered = uncovered.replace(claim.text(), "");
                }
                if (resolvedSupport == null
                        && !p.claims().isEmpty()
                        && uncovered.trim().split("\\s+").length > 12) {
                    claims.add(
                            new Assessment(
                                    uncovered.trim(),
                                    "RELATIONSHIP_OR_INFERENCE",
                                    Status.PARTIALLY_SUPPORTED,
                                    null,
                                    "The cited claim does not cover the remaining assertions about relevance, readiness or best practices. "
                                            + CurrentClaimValidator.technologyExplanation(
                                                    current.evidence())));
                }
                String status =
                        claims.stream().anyMatch(c -> c.status() == Status.SUPERSEDED)
                                ? "SUPERSEDED"
                                : claims.stream()
                                                .anyMatch(
                                                        c ->
                                                                c.status()
                                                                        == Status
                                                                                .JOB_EVIDENCE_MISMATCH)
                                        ? "JOB_EVIDENCE_MISMATCH"
                                        : claims.stream()
                                                        .allMatch(
                                                                c -> c.status() == Status.SUPPORTED)
                                                ? "SUPPORTED"
                                                : claims.stream()
                                                                .anyMatch(
                                                                        c ->
                                                                                c.status()
                                                                                        == Status
                                                                                                .PARTIALLY_SUPPORTED)
                                                        ? "PARTIALLY_SUPPORTED"
                                                        : claims.stream()
                                                                        .anyMatch(
                                                                                c ->
                                                                                        c.status()
                                                                                                == Status
                                                                                                        .UNSUPPORTED)
                                                                ? "UNSUPPORTED"
                                                                : "UNVERIFIABLE";
                if (resolvedSupport != null) {
                    status = resolvedSupport.status().name();
                }
                if (claims.stream().anyMatch(c -> c.kind().equals("REPAIR_CONTRACT"))) {
                    status = "UNVERIFIABLE";
                }
                boolean conflict =
                        anchor.start() >= 0
                                && prior.stream()
                                        .anyMatch(
                                                a ->
                                                        a.start() < anchor.end()
                                                                && anchor.start() < a.end());
                if (anchor.start() >= 0 && status.equals("SUPPORTED") && !conflict) {
                    prior.add(anchor);
                }
                boolean invalidOriginal =
                        anchored != null
                                && p.claims().stream()
                                        .anyMatch(
                                                c -> {
                                                    var source =
                                                            historical.evidence().stream()
                                                                    .filter(
                                                                            e ->
                                                                                    e.id().equals(
                                                                                                    c
                                                                                                            .evidenceId()))
                                                                    .findFirst()
                                                                    .orElse(null);
                                                    return Set.of(
                                                                    Status.SUPERSEDED,
                                                                    Status.UNSUPPORTED,
                                                                    Status.PARTIALLY_SUPPORTED)
                                                            .contains(
                                                                    validator
                                                                            .assess(
                                                                                    anchored,
                                                                                    source,
                                                                                    current
                                                                                            .evidence())
                                                                            .status());
                                                });
                boolean acceptedSpan =
                        anchored != null
                                && !invalidOriginal
                                && jdbc
                                        .queryForList(
                                                "SELECT d.chosen_text FROM writing_review_decisions d JOIN writing_review_suggestions s ON s.id=d.suggestion_id JOIN writing_revisions r ON r.id=s.writing_revision_id WHERE r.writing_content_id=? AND d.disposition IN ('ACCEPTED','EDITED')",
                                                content)
                                        .stream()
                                        .map(d -> (String) d.get("chosen_text"))
                                        .anyMatch(
                                                chosen ->
                                                        chosen != null
                                                                && chosen.contains(anchored)
                                                                && workspace
                                                                        .content()
                                                                        .contains(chosen));
                String anchorState =
                        acceptedSpan
                                ? "ALREADY_RESOLVED_BY_USER"
                                : conflict ? "CONFLICTING_PASSAGE_SPAN" : anchor.state();
                boolean eligible =
                        !"AI_PROHIBITED".equals(workspace.aiPolicy())
                                && status.equals("SUPPORTED")
                                && anchor.start() >= 0
                                && !conflict
                                && !acceptedSpan;
                List<String> labels = new ArrayList<>();
                for (String id : p.evidenceIds()) {
                    var old =
                            historical.evidence().stream()
                                    .filter(e -> e.id().equals(id))
                                    .findFirst()
                                    .orElse(null);
                    var now = validator.currentSource(old, current.evidence());
                    labels.add(label(now));
                }
                Map<String, Object> audit = new LinkedHashMap<>();
                audit.put("historicalRequest", historical);
                audit.put("historicalProposal", p);
                audit.put("currentEvidence", current);
                audit.put("currentClaims", claims);
                if (resolvedSupport != null) {
                    audit.put("resolvedSupport", resolvedSupport);
                }
                String technical = json.writeValueAsString(audit);
                Long suggestionId =
                        jdbc
                                .query(
                                        "SELECT id FROM writing_review_suggestions WHERE writing_revision_id=? AND (rule_key=? OR proposed_text=?) ORDER BY id LIMIT 1",
                                        (r, n) -> r.getLong(1),
                                        workspace.revisionId(),
                                        key,
                                        p.replacement())
                                .stream()
                                .findFirst()
                                .orElse(null);
                if (persist && eligible && suggestionId == null) {
                    suggestionId =
                            jdbc.queryForObject(
                                    "INSERT INTO writing_review_suggestions(writing_revision_id,rule_key,start_offset,end_offset,original_text,proposed_text,reason,checker,suggestion_type,provider,model,evidence_json,validation_json,category) VALUES (?,?,?,?,?,?,?,'CURRENT_EVIDENCE_REVALIDATION','SEMANTIC',?,?,?,?,?) RETURNING id",
                                    Long.class,
                                    workspace.revisionId(),
                                    key,
                                    anchor.start(),
                                    anchor.end(),
                                    anchored,
                                    p.replacement(),
                                    p.reason(),
                                    step.get("provider"),
                                    step.get("model"),
                                    technical,
                                    json.writeValueAsString(claims),
                                    p.category());
                }
                boolean decided =
                        suggestionId != null
                                && jdbc.queryForObject(
                                                "SELECT count(*) FROM writing_review_decisions WHERE suggestion_id=?",
                                                Long.class,
                                                suggestionId)
                                        > 0;
                PartialWritingSuggestionSalvage.Attempt derived = null;
                if (resolvedSupport != null
                        && !status.equals("SUPPORTED")
                        && !claims.stream().anyMatch(c -> c.kind().equals("REPAIR_CONTRACT"))) {
                    derived =
                            salvage.attempt(
                                    p,
                                    resolvedSupport,
                                    current.evidence(),
                                    key,
                                    ((Number) step.get("id")).longValue(),
                                    suggestionId,
                                    fingerprint);
                    audit.put("salvage", derived);
                    if (journalId != null) {
                        audit.put("currentEvidenceReviewId", journalId);
                    }
                    technical = json.writeValueAsString(audit);
                }
                proposals.add(
                        new ProposalReview(
                                key,
                                suggestionId,
                                ((Number) step.get("id")).longValue(),
                                p.category(),
                                p.original(),
                                anchored,
                                p.replacement(),
                                p.reason(),
                                (String) step.get("provider"),
                                (String) step.get("model"),
                                "GENERATED_SUCCESSFULLY",
                                anchorState,
                                status,
                                eligible && suggestionId != null && !decided,
                                List.copyOf(claims),
                                List.copyOf(labels),
                                technical,
                                resolvedSupport));
                if (derived != null && derived.candidate() != null) {
                    String derivedKey = key + "_SUBTRACTED";
                    var supported = derived.validation();
                    boolean canUse =
                            !"AI_PROHIBITED".equals(workspace.aiPolicy())
                                    && anchor.start() >= 0
                                    && !conflict
                                    && !acceptedSpan;
                    Long derivedId =
                            jdbc
                                    .query(
                                            "SELECT id FROM writing_review_suggestions WHERE writing_revision_id=? AND rule_key=?",
                                            (r, n) -> r.getLong(1),
                                            workspace.revisionId(),
                                            derivedKey)
                                    .stream()
                                    .findFirst()
                                    .orElse(null);
                    if (persist && canUse && derivedId == null) {
                        derivedId =
                                jdbc.queryForObject(
                                        "INSERT INTO writing_review_suggestions(writing_revision_id,rule_key,start_offset,end_offset,original_text,proposed_text,reason,checker,suggestion_type,provider,model,evidence_json,validation_json,category) VALUES (?,?,?,?,?,?,?,'DETERMINISTIC_SUBTRACTION','SEMANTIC',?,?,?,?,?) RETURNING id",
                                        Long.class,
                                        workspace.revisionId(),
                                        derivedKey,
                                        anchor.start(),
                                        anchor.end(),
                                        anchored,
                                        derived.candidate(),
                                        derived.explanation(),
                                        step.get("provider"),
                                        step.get("model"),
                                        technical,
                                        json.writeValueAsString(supported),
                                        p.category());
                    }
                    boolean chosen =
                            derivedId != null
                                    && jdbc.queryForObject(
                                                    "SELECT count(*) FROM writing_review_decisions WHERE suggestion_id=?",
                                                    Long.class,
                                                    derivedId)
                                            > 0;
                    var derivedClaims =
                            supported.components().stream()
                                    .map(
                                            c ->
                                                    new Assessment(
                                                            c.text(),
                                                            c.kind(),
                                                            c.status(),
                                                            null,
                                                            c.explanation()))
                                    .toList();
                    proposals.add(
                            new ProposalReview(
                                    derivedKey,
                                    derivedId,
                                    ((Number) step.get("id")).longValue(),
                                    p.category(),
                                    p.original(),
                                    anchored,
                                    derived.candidate(),
                                    derived.explanation(),
                                    (String) step.get("provider"),
                                    (String) step.get("model"),
                                    "DETERMINISTIC_SUBTRACTION",
                                    anchorState,
                                    "SUPPORTED",
                                    canUse && derivedId != null && !chosen,
                                    derivedClaims,
                                    List.copyOf(labels),
                                    technical,
                                    supported));
                    if (canUse) {
                        prior.add(anchor);
                    }
                }
            }
        }
        for (var source : current.evidence()) {
            if (source.kind().equals("APPLICANT_PROJECT")) {
                try {
                    String entity =
                            json.readTree(source.text())
                                    .path("name")
                                    .asText()
                                    .replaceFirst("(?i)^the ", "");
                    for (String paragraph : workspace.content().split("\\n\\s*\\n")) {
                        if (!entity.isBlank()
                                && WritingReferenceNormalization.contains(paragraph, entity)) {
                            for (String sentence : paragraph.split("(?<=[.!?])\\s+(?=[A-Z])")) {
                                if (!sentence.matches(
                                        "(?is).*(front[\\s‑-]*end|back[\\s‑-]*end|wiring|connected).*")) {
                                    continue;
                                }
                                var scoped =
                                        new SemanticWritingReviewService.Proposal(
                                                "CURRENT_PROJECT_MEANING",
                                                sentence,
                                                sentence,
                                                "Current project evidence",
                                                List.of(source.id()),
                                                List.of(),
                                                null);
                                var proof = composite.evaluate(scoped, current.evidence());
                                if (proof.status() != Status.SUPPORTED
                                        && issues.stream()
                                                .noneMatch(
                                                        i ->
                                                                i.passage()
                                                                        .trim()
                                                                        .equals(sentence.trim()))) {
                                    issues.add(
                                            new DraftIssue(
                                                    sentence.trim(),
                                                    proof.status().name(),
                                                    "Your project evidence lists the technologies, but does not establish this frontend/backend connection. Review the implementation claim."));
                                }
                            }
                        }
                    }
                } catch (Exception invalid) {
                    /* No topology is guessed from unreadable project evidence. */
                }
            }
        }
        var exact =
                Pattern.compile("(?i)[^\\n.!?]*\\bexact stack\\b[^\\n.!?]*[.!?]?")
                        .matcher(workspace.content());
        while (exact.find()) {
            if (issues.stream().noneMatch(i -> i.passage().trim().equals(exact.group().trim()))) {
                issues.add(
                        new DraftIssue(
                                exact.group().trim(),
                                "PARTIALLY_SUPPORTED",
                                CurrentClaimValidator.technologyExplanation(current.evidence())));
            }
        }
        // Manual prose is an edit, never a new canonical applicant fact. Recheck exact surviving
        // edits against current authority on every projection, including later evidence changes.
        for (var edited :
                jdbc.queryForList(
                        "SELECT d.chosen_text,s.original_text,s.evidence_json FROM writing_review_decisions d JOIN writing_review_suggestions s ON s.id=d.suggestion_id JOIN writing_revisions r ON r.id=s.writing_revision_id WHERE r.writing_content_id=? AND s.checker='APPLICANT_PASSAGE_EDIT' ORDER BY d.id DESC",
                        content)) {
            String passage = (String) edited.get("chosen_text");
            if (passage == null
                    || !workspace.content().contains(passage)
                    || issues.stream().anyMatch(i -> i.passage().equals(passage))) {
                continue;
            }
            var sources = json.readValue((String) edited.get("evidence_json"), Evidence[].class);
            var scoped =
                    new SemanticWritingReviewService.Proposal(
                            "APPLICANT_PASSAGE_EDIT",
                            passage,
                            passage,
                            "Applicant edit",
                            Arrays.stream(sources)
                                    .filter(
                                            e ->
                                                    Set.of(
                                                                    "APPLICANT_PROJECT",
                                                                    "APPLICANT_EMPLOYMENT")
                                                            .contains(e.kind()))
                                    .map(Evidence::id)
                                    .toList(),
                            List.of());
            var proof =
                    composite.evaluate(
                            scoped,
                            current.evidence(),
                            precedingSentence(workspace.content(), passage));
            if (proof.status() != Status.SUPPORTED) {
                var failing =
                        proof.components().stream()
                                .filter(c -> c.status() != Status.SUPPORTED)
                                .toList();
                var sentences =
                        Arrays.stream(passage.split("(?<=[.!?])\\s+(?=[A-Z])"))
                                .filter(s -> failing.stream().anyMatch(c -> s.contains(c.text())))
                                .toList();
                String target = sentences.size() == 1 ? sentences.getFirst() : passage;
                String context = precedingSentence(workspace.content(), target);
                issues.add(
                        new DraftIssue(
                                target,
                                proof.status().name(),
                                "Your edit is saved. Review the specific wording CareerOS could not verify below.",
                                context,
                                (String) edited.get("original_text"),
                                proof));
            }
        }
        var actions = new ArrayList<PassageAction>();
        for (var issue : issues) {
            actions.add(
                    passageAction(app, content, workspace, issue, proposals, current.evidence()));
        }
        for (var p : proposals) {
            if (p.actionable()
                    && p.anchoredOriginal() != null
                    && actions.stream()
                            .noneMatch(
                                    a ->
                                            a.candidateKey() != null
                                                    && a.candidateKey().equals(p.key()))) {
                var span = anchor(workspace.content(), p.anchoredOriginal());
                if (actions.stream()
                        .noneMatch(
                                a ->
                                        a.anchor().start() < span.end()
                                                && span.start() < a.anchor().end())) {
                    actions.add(
                            passageAction(
                                    app,
                                    content,
                                    workspace,
                                    new DraftIssue(
                                            p.anchoredOriginal(),
                                            "SUPPORTED",
                                            "Review this suggested improvement."),
                                    proposals,
                                    current.evidence()));
                }
            }
        }
        var review =
                new Review(
                        workspace.revisionId(),
                        authority,
                        fingerprint,
                        List.copyOf(issues),
                        List.copyOf(proposals),
                        journalId,
                        List.copyOf(actions),
                        List.copyOf(attributed.values()));
        if (persist) {
            jdbc.update(
                    "INSERT INTO writing_current_evidence_reviews(id,writing_revision_id,evidence_fingerprint,current_evidence_json,review_json) VALUES (?,?,?,?,?) ON CONFLICT DO NOTHING",
                    journalId,
                    workspace.revisionId(),
                    fingerprint,
                    json.writeValueAsString(current),
                    json.writeValueAsString(review));
        }
        return review;
    }

    private PassageAction passageAction(
            Long app,
            Long content,
            WritingWorkspaceService.Workspace workspace,
            DraftIssue issue,
            List<ProposalReview> proposals,
            List<Evidence> evidence) {
        String passage = issue.passage(), explanation = issue.explanation();
        var span = anchor(workspace.content(), passage);
        var matching =
                proposals.stream()
                        .filter(p -> p.anchoredOriginal() != null)
                        .filter(
                                p -> {
                                    var other = anchor(workspace.content(), p.anchoredOriginal());
                                    return span.start() >= 0
                                            && other.start() >= 0
                                            && span.start() < other.end()
                                            && other.start() < span.end();
                                })
                        .toList();
        var candidate =
                matching.stream().filter(ProposalReview::actionable).findFirst().orElse(null);
        boolean withheld =
                proposals.stream()
                        .filter(
                                p ->
                                        matching.contains(p)
                                                || Objects.equals(p.original(), issue.editOrigin()))
                        .filter(p -> !p.actionable())
                        .anyMatch(
                                p -> {
                                    try {
                                        return "TARGETED_PASSAGE_REPAIR"
                                                .equals(
                                                        json.readTree(p.technicalRecord())
                                                                .path("historicalRequest")
                                                                .path("capability")
                                                                .asText());
                                    } catch (Exception invalid) {
                                        return false;
                                    }
                                });
        List<String> refs;
        try {
            refs =
                    WritingPassageService.selectedEvidence(workspace, passage, evidence, "", json)
                            .stream()
                            .map(Evidence::id)
                            .toList();
        } catch (Exception unavailable) {
            refs = List.of();
        }
        List<ClaimDiagnostic> diagnostics =
                issue.validation() == null
                        ? List.of()
                        : issue.validation().components().stream()
                                .filter(c -> c.status() != Status.SUPPORTED)
                                .map(
                                        c -> {
                                            int local = passage.indexOf(c.text());
                                            boolean exact =
                                                    local >= 0
                                                            && passage.indexOf(c.text(), local + 1)
                                                                    < 0
                                                            && span.start() >= 0;
                                            return new ClaimDiagnostic(
                                                    c.text(),
                                                    WritingReferenceNormalization.normalize(
                                                            c.text()),
                                                    c.kind(),
                                                    c.status().name(),
                                                    c.explanation(),
                                                    exact ? span.start() + local : -1,
                                                    exact
                                                            ? span.start()
                                                                    + local
                                                                    + c.text().length()
                                                            : -1,
                                                    workspace.revisionId(),
                                                    c.frameIds(),
                                                    "EDIT_WORDING");
                                        })
                                .distinct()
                                .toList();
        return new PassageAction(
                "EDIT_PASSAGE",
                "PASSAGE:" + digest(content + ":" + passage),
                app,
                content,
                workspace.revisionId(),
                span,
                passage,
                explanation,
                refs,
                candidate == null ? null : candidate.key(),
                withheld,
                issue.context(),
                diagnostics,
                issue.validation());
    }

    static String precedingSentence(String document, String passage) {
        int start = document.indexOf(passage);
        if (start < 0 || document.indexOf(passage, start + 1) >= 0) {
            return "";
        }
        String prefix = document.substring(0, start).stripTrailing();
        int paragraph = prefix.lastIndexOf("\n\n");
        prefix = prefix.substring(paragraph < 0 ? 0 : paragraph + 2);
        String[] sentences = prefix.split("(?<=[.!?])\\s+(?=[A-Z])");
        return sentences.length == 0 ? "" : sentences[sentences.length - 1];
    }

    public List<HistoricalDraft> history(Long app, Long content) {
        var workspace = workspaces.get(app, content);
        var current =
                intelligence.evidenceRequest(
                        app,
                        workspace.employerInstruction(),
                        "PASSAGE_SUGGESTIONS",
                        Capability.SEMANTIC_WRITING_IMPROVEMENTS,
                        null,
                        null);
        List<HistoricalDraft> history = new ArrayList<>();
        for (var row :
                jdbc.queryForList(
                        "SELECT id,revision_number,content,generation_evidence_json FROM writing_revisions WHERE writing_content_id=? AND id<>? ORDER BY revision_number",
                        content,
                        workspace.revisionId())) {
            String text = (String) row.get("content"),
                    metadata = Objects.toString(row.get("generation_evidence_json"), "");
            history.add(
                    new HistoricalDraft(
                            "REVISION_" + row.get("id"),
                            ((Number) row.get("revision_number")).intValue(),
                            metadata.contains("CareerOS deterministic cover-letter composer")
                                    ? "Basic fallback draft"
                                    : "Earlier draft",
                            text,
                            superseded(text, current.evidence())));
        }
        if (workspace.source() != null && workspace.source().firstAssistedDraft() != null) {
            String text = workspace.source().firstAssistedDraft();
            history.add(
                    new HistoricalDraft(
                            "FIRST_DRAFT",
                            0,
                            "First draft",
                            text,
                            superseded(text, current.evidence())));
        }
        for (var step :
                jdbc.queryForList(
                        "SELECT id,output_json,request_json FROM writing_intelligence_steps WHERE application_id=? AND purpose='FIRST_DRAFT' AND output_json IS NOT NULL ORDER BY id",
                        app)) {
            try {
                var request = json.readValue((String) step.get("request_json"), Request.class);
                if (!request.question().equals(workspace.employerInstruction())) {
                    continue;
                }
                String text = json.readValue((String) step.get("output_json"), Result.class).text();
                if (history.stream().noneMatch(d -> d.text().equals(text))) {
                    history.add(
                            new HistoricalDraft(
                                    "ATTEMPT_" + step.get("id"),
                                    0,
                                    "Earlier draft",
                                    text,
                                    superseded(text, current.evidence())));
                }
            } catch (Exception invalid) {
                /* Keep raw historical evidence durable; do not invent a draft projection. */
            }
        }
        return List.copyOf(history);
    }

    private boolean superseded(String body, List<Evidence> evidence) {
        for (String paragraph : body.split("\\n\\s*\\n")) {
            if (composite.attributedClaims(paragraph, evidence).stream()
                    .anyMatch(c -> c.support().status() == Status.SUPERSEDED)) {
                return true;
            }
        }
        return false;
    }

    public static Anchor anchor(String body, String raw) {
        if (raw == null || raw.isBlank()) {
            return new Anchor(-1, -1, "STALE_PASSAGE");
        }
        int exact = body.indexOf(raw);
        if (exact >= 0 && body.indexOf(raw, exact + 1) < 0) {
            return new Anchor(exact, exact + raw.length(), "EXACT");
        }
        String original = raw.replace("\\\"", "\"").replace("\\n", "\n");
        var normalized = normalized(body);
        String target = normalized(original).text();
        int found = normalized.text().indexOf(target);
        if (found < 0 || normalized.text().indexOf(target, found + 1) >= 0) {
            return new Anchor(-1, -1, "STALE_OR_AMBIGUOUS_PASSAGE");
        }
        return new Anchor(
                normalized.indices().get(found),
                normalized.indices().get(found + target.length() - 1) + 1,
                "TRANSPORT_NORMALIZED");
    }

    private record Normalized(String text, List<Integer> indices) {}

    private static Normalized normalized(String text) {
        StringBuilder result = new StringBuilder();
        List<Integer> indices = new ArrayList<>();
        boolean space = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                if (space) {
                    continue;
                }
                c = ' ';
                space = true;
            } else {
                space = false;
                if ("‐‑‒–—".indexOf(c) >= 0) {
                    c = '-';
                }
                if (c == '’') {
                    c = '\'';
                }
                if (c == '“' || c == '”') {
                    c = '"';
                }
            }
            result.append(c);
            indices.add(i);
        }
        return new Normalized(result.toString(), indices);
    }

    private static String digest(String text) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String label(Evidence source) {
        if (source == null) {
            return "No current authoritative source";
        }
        try {
            var data = json.readTree(source.text());
            if (source.kind().equals("APPLICANT_EMPLOYMENT")) {
                return "Current résumé — "
                        + data.path("employer").asText()
                        + " / "
                        + data.path("title").asText();
            }
            if (source.kind().equals("APPLICANT_PROJECT")) {
                return "Current résumé — "
                        + data.path("name").asText()
                        + " · "
                        + data.path("technologies");
            }
            if (source.kind().equals("AUTHORITATIVE_JOB_CONTEXT")) {
                return "Employer requirements — " + data.path("company").asText();
            }
        } catch (Exception invalid) {
            /* Plain applicant knowledge remains a separate evidence kind. */
        }
        return source.kind().replace('_', ' ');
    }
}

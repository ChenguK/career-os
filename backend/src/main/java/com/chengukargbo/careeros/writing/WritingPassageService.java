package com.chengukargbo.careeros.writing;

import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.intelligence.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

/** A focused view into the existing versioned workspace, not a second editor. */
@Service
public class WritingPassageService {
    public record Edit(
            Long revisionId,
            String passage,
            String replacement,
            String operation,
            String operationId,
            String issueId,
            Integer start,
            Integer end,
            boolean confirmed) {
        public Edit(Long revisionId, String passage, String replacement) {
            this(
                    revisionId,
                    passage,
                    replacement,
                    "REPLACE_PASSAGE",
                    null,
                    null,
                    null,
                    null,
                    false);
        }
    }

    private static final String UNSAFE =
            "CareerOS couldn't safely identify this passage in the latest version. Open the full letter to make the change.";

    public record Facts(List<String> facts, List<String> guidance) {}

    private final WritingWorkspaceService workspaces;
    private final CurrentWritingEvidenceService current;
    private final WritingIntelligenceService intelligence;
    private final CompositeWritingEvidenceValidator validator;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public WritingPassageService(
            WritingWorkspaceService w,
            CurrentWritingEvidenceService c,
            WritingIntelligenceService i,
            CompositeWritingEvidenceValidator v,
            JdbcTemplate j,
            ObjectMapper o) {
        workspaces = w;
        current = c;
        intelligence = i;
        validator = v;
        jdbc = j;
        json = o;
    }

    private List<Evidence> evidence(Long app, Long content, String passage) {
        var workspace = workspaces.get(app, content);
        var base =
                intelligence.evidenceRequest(
                        app,
                        workspace.employerInstruction(),
                        "PASSAGE_SUGGESTIONS",
                        Capability.TARGETED_PASSAGE_REPAIR,
                        null,
                        null);
        return selectedEvidence(workspace, passage, base.evidence(), base.preferences(), json);
    }

    static List<Evidence> selectedEvidence(
            WritingWorkspaceService.Workspace workspace,
            String passage,
            List<Evidence> evidence,
            String preferences,
            ObjectMapper json) {
        boolean employment =
                evidence.stream()
                        .filter(e -> e.kind().equals("APPLICANT_EMPLOYMENT"))
                        .anyMatch(
                                e -> {
                                    try {
                                        return WritingReferenceNormalization.contains(
                                                passage,
                                                json.readTree(e.text()).path("employer").asText());
                                    } catch (Exception invalid) {
                                        return false;
                                    }
                                });
        var context =
                SemanticRepairContext.build(
                        workspace.revisionId(),
                        workspace.content(),
                        preferences,
                        List.of(
                                new CurrentWritingEvidenceService.DraftIssue(
                                        passage,
                                        employment ? "SUPERSEDED" : "PARTIALLY_SUPPORTED",
                                        "Current factual issue")),
                        evidence);
        var request =
                new Request(
                        Capability.TARGETED_PASSAGE_REPAIR,
                        "Selected passage",
                        "PASSAGE_SUGGESTIONS",
                        evidence,
                        List.of(),
                        preferences,
                        passage,
                        List.of("TYPED_REPAIR_CONTEXT: " + json.writeValueAsString(context)));
        return SemanticRepairProviderProjection.project(request, json).packet().evidence();
    }

    public Facts facts(Long app, Long content, String passage) {
        var workspace = workspaces.get(app, content);
        anchor(workspace.content(), passage);
        List<String> facts = new ArrayList<>();
        for (var source : evidence(app, content, passage)) {
            if (source.kind().equals("APPLICANT_SUMMARY")) {
                facts.add("Your résumé summary: " + source.text());
                continue;
            }
            var tree = json.readTree(source.text());
            if (source.kind().equals("APPLICANT_PROJECT")) {
                String description = tree.path("description").asText();
                facts.add(
                        tree.path("name").asText()
                                + ": "
                                + (description
                                                .toLowerCase(Locale.ROOT)
                                                .contains("modular full-stack")
                                        ? "a modular full-stack project."
                                        : description));
                facts.add(
                        "Project technologies: "
                                + String.join(", ", values(tree.path("technologies"))));
            }
            if (source.kind().equals("APPLICANT_EMPLOYMENT")) {
                facts.add(
                        tree.path("employer").asText()
                                + ": "
                                + String.join("; ", values(tree.path("responsibilities"))));
            }
            if (source.kind().equals("AUTHORITATIVE_JOB_CONTEXT")) {
                facts.add(
                        tree.path("company").asText()
                                + " is seeking: "
                                + String.join(", ", values(tree.path("technologies")))
                                + ". Employer needs are not proof of your experience.");
            }
        }
        return new Facts(
                List.copyOf(facts),
                List.of(
                        "These facts do not automatically verify every sentence or relationship built from them.",
                        "Compare only technologies supported independently on both sides. Partial overlap is not an exact-stack match.",
                        "A technology list does not establish frontend/backend roles, service/database integration, professional duration, or that the project strengthened your broader experience."));
    }

    private List<String> values(tools.jackson.databind.JsonNode node) {
        List<String> values = new ArrayList<>();
        for (var n : node) {
            values.add(n.asText());
        }
        return values;
    }

    @Transactional
    public WritingWorkspaceService.Workspace edit(Long app, Long content, Edit edit) {
        jdbc.queryForList(
                "SELECT id FROM writing_contents WHERE id=? AND application_id=? FOR UPDATE",
                content,
                app);
        var workspace = workspaces.get(app, content);
        if ("DELETE_PASSAGE".equals(edit.operation())) {
            return delete(app, content, workspace, edit);
        }
        if (edit.operation() != null && !"REPLACE_PASSAGE".equals(edit.operation())) {
            throw new BusinessValidationException("Choose a supported passage operation.");
        }
        if (!Objects.equals(workspace.revisionId(), edit.revisionId())) {
            throw new BusinessValidationException(
                    "The revision changed. Your passage edit was not saved; review the newer wording. Your unsaved text is retained.");
        }
        int start = anchor(workspace.content(), edit.passage());
        if (current.get(app, content).draftIssues().stream()
                .noneMatch(i -> i.passage().equals(edit.passage()))) {
            throw new BusinessValidationException(
                    "This passage is no longer an unresolved improvement. Review the current wording.");
        }
        if (edit.replacement() == null || edit.replacement().isBlank()) {
            throw new BusinessValidationException("Enter your replacement passage.");
        }
        var sources = evidence(app, content, edit.passage());
        var proposal =
                new SemanticWritingReviewService.Proposal(
                        "APPLICANT_PASSAGE_EDIT",
                        edit.passage(),
                        edit.replacement(),
                        "Applicant's exact passage edit",
                        sources.stream()
                                .filter(
                                        e ->
                                                Set.of("APPLICANT_PROJECT", "APPLICANT_EMPLOYMENT")
                                                        .contains(e.kind()))
                                .map(Evidence::id)
                                .toList(),
                        List.of());
        var proof =
                validator.evaluate(
                        proposal,
                        sources,
                        CurrentWritingEvidenceService.precedingSentence(
                                workspace.content(), edit.passage()));
        var next =
                workspaces.saveVersioned(
                        app,
                        content,
                        workspace.content().substring(0, start)
                                + edit.replacement()
                                + workspace.content().substring(start + edit.passage().length()),
                        edit.revisionId());
        if (!Objects.equals(next.revisionId(), workspace.revisionId())) {
            Long id =
                    jdbc.queryForObject(
                            "INSERT INTO writing_review_suggestions(writing_revision_id,rule_key,start_offset,end_offset,original_text,proposed_text,reason,checker,category,validation_json,evidence_json) VALUES (?,?,?,?,?,?,?,'APPLICANT_PASSAGE_EDIT','APPLICANT_PASSAGE_EDIT',?,?) RETURNING id",
                            Long.class,
                            workspace.revisionId(),
                            "MANUAL_" + UUID.randomUUID(),
                            start,
                            start + edit.passage().length(),
                            edit.passage(),
                            edit.replacement(),
                            "Applicant's exact passage edit",
                            json.writeValueAsString(proof),
                            json.writeValueAsString(sources));
            jdbc.update(
                    "INSERT INTO writing_review_decisions(suggestion_id,disposition,chosen_text,successor_revision_id) VALUES (?,'EDITED',?,?)",
                    id,
                    edit.replacement(),
                    next.revisionId());
        }
        current.recover(app, content);
        return next;
    }

    /** Explicit deletion shares the canonical saveVersioned pipeline and existing decision ledger. */
    private WritingWorkspaceService.Workspace delete(
            Long app, Long content, WritingWorkspaceService.Workspace workspace, Edit command) {
        if (!command.confirmed()) {
            throw new BusinessValidationException("Confirm the exact passage deletion first.");
        }
        try {
            UUID.fromString(command.operationId());
        } catch (Exception invalid) {
            throw new BusinessValidationException("A deletion operation identifier is required.");
        }
        String key = "DELETE_" + command.operationId();
        String request = json.writeValueAsString(command);
        var recorded =
                jdbc.queryForList(
                        "SELECT s.evidence_json FROM writing_review_suggestions s JOIN writing_revisions r ON r.id=s.writing_revision_id JOIN writing_review_decisions d ON d.suggestion_id=s.id WHERE r.writing_content_id=? AND s.rule_key=? AND s.checker='APPLICANT_PASSAGE_DELETE'",
                        content,
                        key);
        if (!recorded.isEmpty()) {
            if (!request.equals(
                    json.readTree((String) recorded.getFirst().get("evidence_json"))
                            .path("command")
                            .asText())) {
                throw new BusinessValidationException(
                        "This deletion identifier already belongs to a different operation.");
            }
            return workspace; // Lost response/repeated delivery: never apply the deletion to
            // another revision.
        }
        if (!Objects.equals(workspace.revisionId(), command.revisionId())) {
            throw new BusinessValidationException(UNSAFE);
        }
        int start;
        try {
            start = anchor(workspace.content(), command.passage());
        } catch (BusinessValidationException invalid) {
            throw new BusinessValidationException(UNSAFE);
        }
        int end = start + command.passage().length();
        if (start > 0
                        && Character.isLetterOrDigit(workspace.content().charAt(start - 1))
                        && Character.isLetterOrDigit(command.passage().charAt(0))
                || end < workspace.content().length()
                        && Character.isLetterOrDigit(workspace.content().charAt(end))
                        && Character.isLetterOrDigit(
                                command.passage().charAt(command.passage().length() - 1))) {
            throw new BusinessValidationException(UNSAFE);
        }
        var before = current.get(app, content);
        boolean canonical =
                before.passageActions().stream()
                        .anyMatch(
                                a ->
                                        Objects.equals(a.issueId(), command.issueId())
                                                && Objects.equals(
                                                        a.revisionId(), command.revisionId())
                                                && a.passage().equals(command.passage())
                                                && a.anchor().start() == start
                                                && a.anchor().end() == end);
        if (!canonical
                || !Objects.equals(command.start(), start)
                || !Objects.equals(command.end(), end)) {
            throw new BusinessValidationException(UNSAFE);
        }
        String body = removePassage(workspace.content(), start, end);
        var next = workspaces.saveVersioned(app, content, body, command.revisionId());
        var checked = workspaces.check(app, content);
        var after = current.recover(app, content);
        var audit = new LinkedHashMap<String, Object>();
        audit.put("operation", "DELETE_PASSAGE");
        audit.put("actor", "APPLICANT");
        audit.put("command", request);
        audit.put("sourceRevisionId", workspace.revisionId());
        audit.put("successorRevisionId", next.revisionId());
        audit.put("sourceEvidenceReviewId", before.evidenceReviewId());
        audit.put("successorEvidenceReviewId", after.evidenceReviewId());
        Long id =
                jdbc.queryForObject(
                        "INSERT INTO writing_review_suggestions(writing_revision_id,rule_key,start_offset,end_offset,original_text,proposed_text,reason,checker,category,validation_json,evidence_json) VALUES (?,?,?,?,?,'','Applicant confirmed passage deletion','APPLICANT_PASSAGE_DELETE','DELETE_PASSAGE',?,?) RETURNING id",
                        Long.class,
                        workspace.revisionId(),
                        key,
                        start,
                        end,
                        command.passage(),
                        json.writeValueAsString(after),
                        json.writeValueAsString(audit));
        jdbc.update(
                "INSERT INTO writing_review_decisions(suggestion_id,disposition,chosen_text,successor_revision_id) VALUES (?,'EDITED','',?)",
                id,
                next.revisionId());
        return checked;
    }

    /** Clean only whitespace touching the removed range; unrelated formatting is byte-preserved. */
    static String removePassage(String body, int start, int end) {
        if (start < 0 || end <= start || end > body.length()) {
            throw new BusinessValidationException(UNSAFE);
        }
        String left = body.substring(0, start), right = body.substring(end);
        int l = left.length(), r = 0;
        while (l > 0 && Character.isWhitespace(left.charAt(l - 1))) {
            l--;
        }
        while (r < right.length() && Character.isWhitespace(right.charAt(r))) {
            r++;
        }
        String leftGap = left.substring(l), rightGap = right.substring(0, r);
        if (l == 0) {
            return right.substring(r);
        }
        if (r == right.length()) {
            return left.substring(0, l);
        }
        boolean leftBreak = leftGap.contains("\n"), rightBreak = rightGap.contains("\n");
        if (leftBreak || rightBreak) {
            return left.substring(0, l)
                    + (leftGap.contains("\n\n") || rightGap.contains("\n\n") ? "\n\n" : "\n")
                    + right.substring(r);
        }
        return left.substring(0, l)
                + (leftGap.isEmpty() && rightGap.isEmpty() ? "" : " ")
                + right.substring(r);
    }

    static int anchor(String body, String passage) {
        if (passage == null || passage.isBlank()) {
            throw new BusinessValidationException("Select a current passage.");
        }
        int start = body.indexOf(passage);
        if (start < 0 || body.indexOf(passage, start + 1) >= 0) {
            throw new BusinessValidationException(
                    "The passage is absent or ambiguous. Review current wording.");
        }
        return start;
    }
}

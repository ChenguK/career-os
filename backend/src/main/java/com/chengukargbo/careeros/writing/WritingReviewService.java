package com.chengukargbo.careeros.writing;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Transactional
public class WritingReviewService {
    public record Suggestion(
            Long id,
            Long revisionId,
            String key,
            int start,
            int end,
            String original,
            String replacement,
            String reason,
            String checker,
            String disposition,
            String chosenText,
            Long successorRevisionId,
            String suggestionType,
            String provider,
            String model,
            String evidenceJson,
            String validationJson,
            String category,
            Long sourceSuggestionId,
            String createdAt) {}

    public record Decision(Long revisionId, String disposition, String editedText) {}

    private final WritingWorkspaceService workspaces;
    private final JdbcTemplate jdbc;
    private CurrentWritingEvidenceService current;

    @org.springframework.beans.factory.annotation.Autowired
    public void setCurrent(
            @org.springframework.context.annotation.Lazy CurrentWritingEvidenceService current) {
        this.current = current;
    }

    public WritingReviewService(WritingWorkspaceService workspaces, JdbcTemplate jdbc) {
        this.workspaces = workspaces;
        this.jdbc = jdbc;
    }

    public List<Suggestion> inspect(Long app, Long content) {
        var workspace = workspaces.get(app, content);
        for (var proposal : WritingSuggestionRules.inspect(workspace.content())) {
            jdbc.update(
                    "INSERT INTO writing_review_suggestions(writing_revision_id,rule_key,start_offset,end_offset,original_text,proposed_text,reason) VALUES (?,?,?,?,?,?,?) ON CONFLICT DO NOTHING",
                    workspace.revisionId(),
                    proposal.key(),
                    proposal.start(),
                    proposal.end(),
                    proposal.original(),
                    proposal.replacement(),
                    proposal.reason());
        }
        return list(workspace.revisionId());
    }

    @Transactional(readOnly = true)
    public List<Suggestion> get(Long app, Long content) {
        return list(workspaces.get(app, content).revisionId());
    }

    @Transactional(readOnly = true)
    public List<Suggestion> history(Long app, Long content) {
        workspaces.get(app, content);
        return jdbc.query(
                "SELECT s.*,d.disposition,d.chosen_text,d.successor_revision_id FROM writing_review_suggestions s JOIN writing_revisions r ON r.id=s.writing_revision_id JOIN writing_review_decisions d ON d.suggestion_id=s.id WHERE r.writing_content_id=? ORDER BY d.id",
                this::map,
                content);
    }

    private List<Suggestion> list(Long revision) {
        return jdbc.query(
                "SELECT s.*,d.disposition,d.chosen_text,d.successor_revision_id FROM writing_review_suggestions s LEFT JOIN writing_review_decisions d ON d.suggestion_id=s.id WHERE s.writing_revision_id=? ORDER BY s.start_offset,s.id",
                this::map,
                revision);
    }

    private Suggestion map(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Suggestion(
                r.getLong("id"),
                r.getLong("writing_revision_id"),
                r.getString("rule_key"),
                r.getInt("start_offset"),
                r.getInt("end_offset"),
                r.getString("original_text"),
                r.getString("proposed_text"),
                r.getString("reason"),
                r.getString("checker"),
                r.getString("disposition"),
                r.getString("chosen_text"),
                (Long) r.getObject("successor_revision_id"),
                r.getString("suggestion_type"),
                r.getString("provider"),
                r.getString("model"),
                r.getString("evidence_json"),
                r.getString("validation_json"),
                r.getString("category"),
                (Long) r.getObject("source_suggestion_id"),
                r.getString("created_at"));
    }

    public WritingWorkspaceService.Workspace decide(
            Long app, Long content, Long id, Decision decision) {
        jdbc.queryForList(
                "SELECT id FROM writing_contents WHERE id=? AND application_id=? FOR UPDATE",
                content,
                app);
        var workspace = workspaces.get(app, content);
        if (!Objects.equals(workspace.revisionId(), decision.revisionId())) {
            throw invalid("The revision changed. Review suggestions for the current revision");
        }
        // Lock the suggestion to prevent double decisions; historical decisions are never
        // overwritten.
        jdbc.queryForList("SELECT id FROM writing_review_suggestions WHERE id=? FOR UPDATE", id);
        var suggestion =
                list(workspace.revisionId()).stream()
                        .filter(s -> Objects.equals(s.id(), id))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        invalid(
                                                "Suggestion is not for the current writing revision"));
        if (suggestion.disposition() != null) {
            throw invalid("This suggestion already has a recorded decision");
        }
        if ("SEMANTIC".equals(suggestion.suggestionType())
                && !"REJECTED".equals(decision.disposition())) {
            current.requireActionable(app, content, id);
        }
        String chosen =
                switch (decision.disposition()) {
                    case "ACCEPTED" -> suggestion.replacement();
                    case "REJECTED" -> suggestion.original();
                    case "EDITED" -> {
                        if (decision.editedText() == null) {
                            throw invalid("Supply your edited replacement");
                        }
                        yield decision.editedText();
                    }
                    default ->
                            throw invalid("Choose Use suggestion, Keep mine, or Edit suggestion");
                };
        if (!workspace
                .content()
                .substring(suggestion.start(), suggestion.end())
                .equals(suggestion.original())) {
            throw invalid("The original passage no longer matches this revision");
        }
        String body =
                workspace.content().substring(0, suggestion.start())
                        + chosen
                        + workspace.content().substring(suggestion.end());
        var next =
                "REJECTED".equals(decision.disposition())
                        ? workspace
                        : "SEMANTIC".equals(suggestion.suggestionType())
                                ? workspaces.saveSemanticSuggestion(
                                        app,
                                        content,
                                        body,
                                        suggestion.provider(),
                                        suggestion.model(),
                                        id)
                                : workspaces.save(app, content, body);
        jdbc.update(
                "INSERT INTO writing_review_decisions(suggestion_id,disposition,chosen_text,successor_revision_id) VALUES (?,?,?,?)",
                id,
                decision.disposition(),
                chosen,
                Objects.equals(next.revisionId(), workspace.revisionId())
                        ? null
                        : next.revisionId());
        if (!Objects.equals(next.revisionId(), workspace.revisionId())) {
            for (var remaining : list(workspace.revisionId())) {
                if (remaining.disposition() != null) {
                    continue;
                }
                // Carry only independent, unchanged spans. The old proposal stays historical; the
                // new anchor belongs to the successor.
                if (remaining.start() < suggestion.end() && remaining.end() > suggestion.start()) {
                    continue;
                }
                int start =
                        remaining.start()
                                + (remaining.start() >= suggestion.end()
                                        ? chosen.length() - suggestion.original().length()
                                        : 0);
                if (start < 0
                        || start + remaining.original().length() > next.content().length()
                        || !next.content()
                                .substring(start, start + remaining.original().length())
                                .equals(remaining.original())) {
                    continue;
                }
                jdbc.update(
                        "INSERT INTO writing_review_suggestions(writing_revision_id,rule_key,start_offset,end_offset,original_text,proposed_text,reason,checker,suggestion_type,provider,model,evidence_json,validation_json,category,source_suggestion_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING",
                        next.revisionId(),
                        remaining.key(),
                        start,
                        start + remaining.original().length(),
                        remaining.original(),
                        remaining.replacement(),
                        remaining.reason(),
                        remaining.checker(),
                        remaining.suggestionType(),
                        remaining.provider(),
                        remaining.model(),
                        remaining.evidenceJson(),
                        remaining.validationJson(),
                        remaining.category(),
                        remaining.id());
            }
        }
        return next;
    }

    private BusinessValidationException invalid(String message) {
        return new BusinessValidationException(message);
    }
}

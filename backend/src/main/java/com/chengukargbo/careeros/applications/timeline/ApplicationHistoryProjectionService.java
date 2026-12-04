package com.chengukargbo.careeros.applications.timeline;

import com.chengukargbo.careeros.applications.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class ApplicationHistoryProjectionService {
    private final JdbcTemplate jdbc;
    private final ApplicationRepository applications;

    public ApplicationHistoryProjectionService(
            JdbcTemplate jdbc, ApplicationRepository applications) {
        this.jdbc = jdbc;
        this.applications = applications;
    }

    public List<ApplicationHistoryItem> project(Long applicationId) {
        if (!applications.existsById(applicationId)) {
            throw new ApplicationNotFoundException(applicationId);
        }
        List<ApplicationHistoryItem> out = new ArrayList<>();
        add(
                out,
                "select id,occurred_at,new_status,source,previous_status from application_status_history where application_id=? order by occurred_at,id",
                applicationId,
                this::status);
        add(
                out,
                "select min(e.id) as id,min(e.occurred_at) as at from application_batch_events e join application_batch_items i on i.id=e.batch_item_id where i.application_id=? and e.event_type='ITEM_STARTED' having count(*)>0",
                applicationId,
                r ->
                        event(
                                "batch-start-" + r.getLong("id"),
                                time(r, "at"),
                                "PREPARATION",
                                "Started application in batch",
                                "CAREER_OS",
                                "IMPORTANT",
                                "BATCH"));
        add(
                out,
                "select preparation_session_id as id,min(created_at) as at,max(resolved_at) as done,bool_and(state='RESOLVED') as complete from application_human_review_tasks where application_id=? and category='REVIEW_GENERATED_WRITTEN_RESPONSE' and external_control_id is not null and external_control_id not like 'NARRATIVE:%' group by preparation_session_id",
                applicationId,
                r -> {
                    out.add(
                            event(
                                    "questions-open-" + r.getLong("id"),
                                    time(r, "at"),
                                    "HUMAN_REVIEW",
                                    "Needs You: Application Questions",
                                    "CAREER_OS",
                                    "IMPORTANT",
                                    "QUESTION_SEQUENCE"));
                    return r.getBoolean("complete")
                            ? event(
                                    "questions-done-" + r.getLong("id"),
                                    time(r, "done"),
                                    "HUMAN_REVIEW",
                                    "Required questions completed",
                                    "USER",
                                    "IMPORTANT",
                                    "QUESTION_SEQUENCE")
                            : null;
                });
        add(
                out,
                "select min(r.id) as id,min(r.created_at) as at from writing_revisions r join writing_contents c on c.id=r.writing_content_id where c.application_id=? and r.authorship='AI_GENERATED' having count(*)>0",
                applicationId,
                r ->
                        event(
                                "writing-" + r.getLong("id"),
                                time(r, "at"),
                                "PREPARATION",
                                "Cover letter draft prepared — review required",
                                "CAREER_OS",
                                "IMPORTANT",
                                "WRITING"));
        add(
                out,
                "select id,created_at,resolved_at,compact_status,state from application_human_review_tasks where application_id=? and category in ('COMPLETE_HUMAN_CHALLENGE','FINAL_APPLICATION_REVIEW','HUMAN_PROVIDER_INPUT_REQUIRED') order by created_at,id",
                applicationId,
                this::human);
        add(
                out,
                "select id,occurred_at,status,interaction_count from submission_attempt_results where application_id=? and interaction_count>0 order by occurred_at,id",
                applicationId,
                r ->
                        event(
                                "submit-attempt-" + r.getLong("id"),
                                time(r, "occurred_at"),
                                "SUBMISSION",
                                r.getString("status").equals("SUBMISSION_VERIFIED")
                                        ? "Application submitted"
                                        : "Submission attempted",
                                "CAREER_OS",
                                "IMPORTANT",
                                "SUBMISSION"));
        add(
                out,
                "select id,observed_at,outcome from submission_provider_verifications where application_id=? and outcome='ACCEPTED' order by observed_at,id",
                applicationId,
                r ->
                        event(
                                "submit-accepted-" + r.getLong("id"),
                                time(r, "observed_at"),
                                "SUBMISSION",
                                "Application submitted",
                                "PROVIDER",
                                "IMPORTANT",
                                "SUBMISSION_ACCEPTED"));
        out.removeIf(Objects::isNull);
        out.sort(
                Comparator.comparing(ApplicationHistoryItem::timestamp)
                        .thenComparing(ApplicationHistoryItem::id));
        return deduplicate(out);
    }

    private interface Row {
        ApplicationHistoryItem map(ResultSet r) throws SQLException;
    }

    private void add(List<ApplicationHistoryItem> out, String sql, Long id, Row row) {
        out.addAll(jdbc.query(sql, (r, n) -> row.map(r), id));
    }

    private ApplicationHistoryItem status(ResultSet r) throws SQLException {
        String value = r.getString("new_status"),
                previous = r.getString("previous_status"),
                source = r.getString("source");
        String message =
                previous == null
                        ? ("IMPORT".equals(source) ? "Imported" : "Added manually")
                        : ("APPLIED".equals(value) && "USER".equals(source)
                                ? "Submitted manually by user"
                                : statusMessage(value));
        return event(
                "status-" + r.getLong("id"),
                time(r, "occurred_at"),
                previous == null ? "DISCOVERY" : "HIRING_PROCESS",
                message,
                "USER".equals(source) ? "USER" : "SYSTEM",
                "IMPORTANT",
                "STATUS");
    }

    private ApplicationHistoryItem automation(ResultSet r) throws SQLException {
        String state = r.getString("new_state");
        String message =
                switch (state) {
                    case "APPROVED_FOR_PREP" -> "Approved for application preparation";
                    case "READY_FOR_REVIEW" -> "Application ready for review";
                    case "APPROVED_TO_SUBMIT" -> "Application approved for submission";
                    default -> "Application preparation blocked";
                };
        return event(
                "automation-" + r.getLong("id"),
                time(r, "occurred_at"),
                "PREPARATION",
                message,
                "USER".equals(r.getString("source")) ? "USER" : "CAREER_OS",
                "IMPORTANT",
                "AUTOMATION");
    }

    private ApplicationHistoryItem human(ResultSet r) throws SQLException {
        String kind = r.getString("compact_status"), state = r.getString("state");
        String opened =
                switch (kind) {
                    case "CAPTCHA" -> "CAPTCHA required";
                    case "QUESTION" -> "Human response required";
                    case "REVIEW" -> "Final review required";
                    default -> "Manual action required";
                };
        if ("RESOLVED".equals(state)) {
            String done =
                    switch (kind) {
                        case "CAPTCHA" -> "You completed CAPTCHA";
                        case "QUESTION" -> "You completed the required question";
                        case "REVIEW" -> "Final review completed";
                        default -> "Manual action completed";
                    };
            return event(
                    "human-resolved-" + r.getLong("id"),
                    time(r, "resolved_at"),
                    "HUMAN_REVIEW",
                    done,
                    "USER",
                    "IMPORTANT",
                    kind);
        }
        return event(
                "human-" + r.getLong("id"),
                time(r, "created_at"),
                "HUMAN_REVIEW",
                opened,
                "CAREER_OS",
                "IMPORTANT",
                kind);
    }

    static List<ApplicationHistoryItem> deduplicate(List<ApplicationHistoryItem> source) {
        boolean accepted =
                source.stream().anyMatch(i -> "SUBMISSION_ACCEPTED".equals(i.detailType()));
        Map<String, ApplicationHistoryItem> unique = new LinkedHashMap<>();
        Set<String> compact =
                Set.of("AUTOMATION", "PREPARATION", "MATERIAL_UPLOAD", "FIELD_PREPARATION");
        for (var item : source) {
            if (accepted
                    && "Application submitted".equals(item.message())
                    && !"SUBMISSION_ACCEPTED".equals(item.detailType())) {
                continue;
            }
            String key =
                    compact.contains(item.detailType())
                            ? item.message()
                            : item.message() + "|" + item.timestamp().withNano(0);
            ApplicationHistoryItem old = unique.get(key);
            if (old == null || "SUBMISSION_ACCEPTED".equals(item.detailType())) {
                unique.put(key, item);
            }
        }
        return unique.values().stream()
                .sorted(
                        Comparator.comparing(ApplicationHistoryItem::timestamp)
                                .thenComparing(ApplicationHistoryItem::id))
                .toList();
    }

    static String statusMessage(String value) {
        return switch (value) {
            case "PHONE_SCREEN" -> "Phone Screen";
            case "INTERVIEW_ONE" -> "Interview";
            case "INTERVIEW_TWO" -> "Final Interview";
            case "OFFER" -> "Offer";
            case "REJECTED" -> "Rejected";
            case "WITHDRAWN" -> "Withdrawn";
            case "APPLIED" -> "Application submitted";
            case "CLOSED" -> "Application closed";
            default -> "Status changed to " + value.toLowerCase(Locale.ROOT).replace('_', ' ');
        };
    }

    private static String prepared(String key) {
        return switch (Objects.toString(key, "")) {
            case "full_name" -> "Name prepared";
            case "email" -> "Email prepared";
            default -> "Required information prepared";
        };
    }

    private static String answerMessage(String question, boolean reused) {
        String safe =
                question == null
                        ? "required question"
                        : question.replaceAll("[\\r\\n]+", " ").trim();
        if (safe.length() > 140) {
            safe = safe.substring(0, 137) + "…";
        }
        return reused
                ? "CareerOS used your saved answer for \"" + safe + "\""
                : "You answered \"" + safe + "\"";
    }

    private static ApplicationHistoryItem event(
            String id,
            OffsetDateTime at,
            String category,
            String message,
            String actor,
            String importance,
            String detail) {
        return new ApplicationHistoryItem(id, at, category, message, actor, importance, detail);
    }

    private static OffsetDateTime time(ResultSet r, String column) throws SQLException {
        return r.getObject(column, OffsetDateTime.class);
    }
}

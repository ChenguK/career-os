package com.chengukargbo.careeros.reconciliation;

import static com.chengukargbo.careeros.reconciliation.HistoricalEvidencePolicy.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import tools.jackson.databind.ObjectMapper;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@Transactional
public class HistoricalReconciliationService {
    public record Intake(
            String source,
            Outcome proposedOutcome,
            String description,
            String sourceReference,
            OffsetDateTime evidenceDate) {}

    public record ApplicantIntake(
            String source,
            String description,
            String sourceReference,
            OffsetDateTime evidenceDate) {}

    public record ApplicantEvidence(
            UUID id,
            String source,
            String description,
            boolean attachment,
            OffsetDateTime createdAt) {}

    public record ApplicantView(
            String reviewStatus,
            String reviewMessage,
            String inquiry,
            List<ApplicantEvidence> evidence,
            boolean currentFormReviewAvailable) {}

    @Transactional(readOnly = true)
    public ApplicantView applicantView(Long app, UUID operation) {
        var audit = view(app, operation);
        var entries = audit.events();
        boolean complete = !entries.isEmpty() && "DECISION".equals(entries.getLast().kind());
        boolean available = reviewerToken.length() >= 32 && !reviewerId.isBlank();
        String status = complete ? "COMPLETE" : available ? "PENDING" : "UNAVAILABLE";
        String reviewed =
                switch (audit.outcome()) {
                    case "CONFIRMED_SUBMITTED" ->
                            "Independent review confirms an application was submitted. Do not submit again.";
                    case "EXISTING_DRAFT_OR_ATTACHMENTS" ->
                            "A draft or attachments already exist. CareerOS cannot safely resume them. Ask the employer how to continue without creating a duplicate.";
                    case "VERIFIED_NO_APPLICATION_CHANGING_EFFECT" ->
                            "Review is complete. Check the current form requirements and review any changes before giving new permission to continue.";
                    default ->
                            "Review could not establish what happened. Obtain clearer employer confirmation before continuing.";
                };
        String message =
                complete
                        ? reviewed
                        : available
                                ? "Independent review is pending. Your information has not been independently verified. Continuing remains blocked."
                                : "Independent review is unavailable until CareerOS configures an authorized reviewer. Keep your confirmation and contact CareerOS support to arrange review. Continuing remains blocked.";
        return new ApplicantView(
                status,
                message,
                audit.inquiry(),
                entries.stream()
                        .filter(e -> "EVIDENCE".equals(e.kind()))
                        .map(
                                e ->
                                        new ApplicantEvidence(
                                                e.id(),
                                                e.source(),
                                                e.description(),
                                                e.attachment(),
                                                e.createdAt()))
                        .toList(),
                "VERIFIED_NO_APPLICATION_CHANGING_EFFECT".equals(audit.outcome()));
    }

    public ApplicantView applicantIntake(
            Long app, UUID operation, ApplicantIntake request, MultipartFile file)
            throws IOException {
        if (request == null || request.source() == null || request.source().isBlank()) {
            throw invalid("Choose an evidence type and provide a file or description.");
        }
        String description = request.description();
        if ((description == null || description.isBlank()) && file != null && !file.isEmpty()) {
            description = "Evidence file provided for independent review.";
        }
        intake(
                app,
                operation,
                new Intake(
                        request.source(),
                        Outcome.UNRESOLVED,
                        description,
                        request.sourceReference(),
                        request.evidenceDate()),
                file);
        return applicantView(app, operation);
    }

    public record Review(
            List<UUID> evidenceIds,
            Outcome proposedOutcome,
            Verification verification,
            String rationale,
            UUID expectedLatestId,
            java.time.LocalDate submissionDate) {}

    public record Event(
            UUID id,
            String kind,
            String source,
            Outcome proposedOutcome,
            String confirmedOutcome,
            String description,
            String sourceReference,
            OffsetDateTime evidenceDate,
            String sha256,
            long bytes,
            boolean attachment,
            String actor,
            UUID supersedesId,
            String assessment,
            OffsetDateTime createdAt) {}

    public record View(
            UUID operationId,
            String originalState,
            String originalScope,
            String provider,
            String destination,
            List<Map<String, Object>> timeline,
            List<Event> events,
            String outcome,
            String nextStep,
            String inquiry,
            boolean executionPermitted) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final CareerMaterialStorage storage;
    private final com.chengukargbo.careeros.applications.HistoricalSubmissionReconciliationService
            lifecycle;
    private final String reviewerToken, reviewerId;
    private final java.nio.file.Path storageRoot;

    public HistoricalReconciliationService(
            JdbcTemplate jdbc,
            ObjectMapper json,
            @Value("${careeros.reconciliation.storage-root:${user.home}/.careeros/reconciliation}")
                    String root,
            @Value("${careeros.reconciliation.reviewer-token:}") String token,
            @Value("${careeros.reconciliation.reviewer-id:}") String reviewerId,
            com.chengukargbo.careeros.applications.HistoricalSubmissionReconciliationService
                    lifecycle) {
        this.lifecycle = lifecycle;
        this.jdbc = jdbc;
        this.json = json;
        this.storageRoot = java.nio.file.Path.of(root).toAbsolutePath().normalize();
        this.storage = new LocalCareerMaterialStorage(root);
        this.reviewerToken = token;
        this.reviewerId = reviewerId;
    }

    // Every new item invalidates a prior no-change clearance. Confirmed receipt always blocks
    // duplicates.
    public static String unresolved(String alias) {
        return "("
                + alias
                + ".state not in ('CONFIRMED','RECONCILED_NO_APPLICATION_CHANGE') and not exists(select 1 from historical_reconciliation_events h where h.operation_id="
                + alias
                + ".id and h.id=(select x.id from historical_reconciliation_events x where x.operation_id="
                + alias
                + ".id order by x.created_at desc,x.id desc limit 1) and h.confirmed_outcome='VERIFIED_NO_APPLICATION_CHANGING_EFFECT' and exists(select 1 from provider_form_inspections i where i.provider_upload_operation_id="
                + alias
                + ".id and i.state='ADOPTED' and i.created_at>h.created_at and exists(select 1 from preparation_approvals p where p.application_id="
                + alias
                + ".application_id and p.snapshot_id=i.adopted_snapshot_id and p.approved_at>i.completed_at))))";
    }

    public static String clearedRoot(String alias) {
        return "(exists(select 1 from provider_upload_operations c where c.application_execution_operation_id="
                + alias
                + ".id) and not exists(select 1 from provider_upload_operations c where c.application_execution_operation_id="
                + alias
                + ".id and ("
                + unresolved("c")
                + " or not exists(select 1 from historical_reconciliation_events h where h.operation_id=c.id and h.id=(select x.id from historical_reconciliation_events x where x.operation_id=c.id order by x.created_at desc,x.id desc limit 1) and h.confirmed_outcome='VERIFIED_NO_APPLICATION_CHANGING_EFFECT'))))";
    }

    public static String submissionBlock() {
        return "exists(select 1 from historical_reconciliation_events where application_id=? and confirmed_outcome='CONFIRMED_SUBMITTED')";
    }

    private Map<String, Object> operation(Long app, UUID id, boolean lock) {
        var rows =
                jdbc.queryForList(
                        "select * from provider_upload_operations where application_id=? and id=?"
                                + (lock ? " for update" : ""),
                        app,
                        id);
        if (rows.size() != 1) {
            throw invalid("Historical operation not found for this application.");
        }
        return rows.getFirst();
    }

    @Transactional(readOnly = true)
    public View view(Long app, UUID id) {
        var op = operation(app, id, false);
        var events = events(app, id);
        String outcome =
                events.isEmpty()
                        ? "UNRESOLVED"
                        : Objects.toString(events.getLast().confirmedOutcome(), "UNRESOLVED");
        if (events.stream().anyMatch(e -> "CONFIRMED_SUBMITTED".equals(e.confirmedOutcome()))) {
            outcome = "CONFIRMED_SUBMITTED";
        }
        String next =
                switch (outcome) {
                    case "CONFIRMED_SUBMITTED" ->
                            "Submission evidence was independently reviewed. Do not submit again.";
                    case "EXISTING_DRAFT_OR_ATTACHMENTS" ->
                            "Existing employer state requires a supported resume path. Restarting or overwriting is blocked; obtain employer assistance.";
                    case "VERIFIED_NO_APPLICATION_CHANGING_EFFECT" ->
                            "Independent review established no application-changing effect. The old permission remains closed. A new current form inspection, compatibility checks, current approvals and fresh authorization are still required.";
                    default ->
                            "Provide an identifiable employer confirmation, receipt, portal status or support response. Applicant-provided records require independent review. If none exists, ask the employer whether an application, draft or attachments exist. Execution remains blocked.";
                };
        var timeline =
                jdbc.queryForList(
                        "select e.event_type,e.occurred_at,e.execution_stage,e.sanitized_error_code,e.safe_failure_classification from preparation_execution_attempts a join preparation_execution_attempt_events e on e.attempt_id=a.id where a.execution_authorization_id=? and a.application_id=? order by e.occurred_at,e.id",
                        op.get("execution_authorization_id"),
                        app);
        var scope = tree(op.get("scope_json").toString());
        String destination = scope.path("destinationUrl").asText("");
        String employer = scope.path("employer").asText("the employer");
        return new View(
                id,
                op.get("state").toString(),
                op.get("permitted_operation")
                        + "; approved-answer restoration="
                        + op.get("restore_approved_answers_authorized")
                        + "; upload="
                        + op.get("upload_authorized")
                        + "; submission="
                        + op.get("submission_authorized"),
                scope.path("provider").asText(""),
                destination,
                timeline,
                events,
                outcome,
                next,
                "Hello "
                        + employer
                        + ", please confirm whether an application, draft, or uploaded attachments exist for me for the requisition at "
                        + destination
                        + " associated with my attempt on "
                        + op.get("created_at")
                        + ". Please include the requisition identity and relevant dates. I want to avoid a duplicate application. Thank you.",
                false);
    }

    public Event intake(Long app, UUID operation, Intake request, MultipartFile file)
            throws IOException {
        requireHistorical(app, operation);
        if (request == null
                || request.proposedOutcome() == null
                || !Set.of(
                                "EMPLOYER_EMAIL",
                                "RECEIPT",
                                "PORTAL_STATUS",
                                "EMPLOYER_SUPPORT",
                                "SCREENSHOT",
                                "APPLICANT_OBSERVATION",
                                "OTHER",
                                "NO_EVIDENCE")
                        .contains(request.source())) {
            throw invalid("Choose an evidence source and proposed outcome.");
        }
        String description =
                bounded(request.description(), 6000, "Describe the evidence or what is missing.");
        String reference =
                request.sourceReference() == null
                        ? null
                        : boundedOptional(request.sourceReference(), 1000);
        if (request.evidenceDate() != null
                && request.evidenceDate().isAfter(OffsetDateTime.now())) {
            throw invalid("Evidence date cannot be in the future.");
        }
        byte[] bytes = null;
        String mime = null;
        if (file != null && !file.isEmpty()) {
            if (file.getSize() > 5242880) {
                throw invalid("Evidence files must be 5 MB or smaller.");
            }
            try (var stream = file.getInputStream()) {
                bytes = stream.readNBytes(5242881);
            }
            if (bytes.length > 5242880) {
                throw invalid("Evidence files must be 5 MB or smaller.");
            }
            mime = detect(bytes);
        }
        if ("NO_EVIDENCE".equals(request.source())
                && (bytes != null || request.proposedOutcome() != Outcome.UNRESOLVED)) {
            throw invalid("No-evidence reports cannot establish an outcome.");
        }
        String contentHash =
                hash(
                        bytes == null
                                ? (request.source()
                                                + "|"
                                                + description
                                                + "|"
                                                + reference
                                                + "|"
                                                + request.evidenceDate()
                                                + "|"
                                                + request.proposedOutcome())
                                        .getBytes(StandardCharsets.UTF_8)
                                : bytes);
        String kind = "NO_EVIDENCE".equals(request.source()) ? "NO_EVIDENCE" : "EVIDENCE";
        var duplicate =
                jdbc.queryForList(
                        "select id from historical_reconciliation_events where operation_id=? and event_kind=? and content_sha256=?",
                        operation,
                        kind,
                        contentHash);
        if (!duplicate.isEmpty()) {
            return events(app, operation).stream()
                    .filter(e -> e.id().equals(duplicate.getFirst().get("id")))
                    .findFirst()
                    .orElseThrow();
        }
        UUID id = UUID.randomUUID(), previous = latest(app, operation);
        if (bytes != null) {
            java.nio.file.Files.createDirectories(storageRoot);
            if (java.nio.file.Files.getFileStore(storageRoot).supportsFileAttributeView("posix")) {
                java.nio.file.Files.setPosixFilePermissions(
                        storageRoot,
                        java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
            }
        }
        String key = bytes == null ? null : storage.store(new ByteArrayInputStream(bytes));
        // Compensate file storage on transaction rollback; files are never material-selection
        // records.
        if (key != null) {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .registerSynchronization(
                            new org.springframework.transaction.support
                                    .TransactionSynchronization() {
                                public void afterCompletion(int status) {
                                    if (status != STATUS_COMMITTED) {
                                        try {
                                            storage.delete(key);
                                        } catch (IOException ignored) {
                                            /* No evidence contents or path are logged. */
                                        }
                                    }
                                }
                            });
        }
        Assessment assessment = assess(Outcome.UNRESOLVED, null, false, false);
        append(
                id,
                app,
                operation,
                kind,
                request.source(),
                request.proposedOutcome(),
                null,
                description,
                reference,
                request.evidenceDate(),
                contentHash,
                key,
                bytes == null ? 0 : bytes.length,
                mime,
                "APPLICANT",
                previous,
                List.of(),
                encode(assessment));
        return events(app, operation).getLast();
    }

    public Event review(Long app, UUID operation, Review request, String token) {
        authorizeReviewer(token);
        requireHistorical(app, operation);
        if (request == null
                || request.proposedOutcome() == null
                || request.evidenceIds() == null
                || request.evidenceIds().isEmpty()) {
            throw invalid("A review requires evidence references.");
        }
        String rationale =
                bounded(
                        request.rationale(),
                        6000,
                        "An independent assessment rationale is required.");
        var all = events(app, operation);
        UUID latest = latest(app, operation);
        if (!Objects.equals(latest, request.expectedLatestId())) {
            throw invalid("Evidence changed. Review the latest evidence before deciding.");
        }
        var evidence = all.stream().filter(e -> e.kind().equals("EVIDENCE")).toList();
        if (evidence.isEmpty()
                || !new HashSet<>(evidence.stream().map(Event::id).toList())
                        .equals(new HashSet<>(request.evidenceIds()))) {
            throw invalid("Review must include every evidence item for this operation.");
        }
        boolean conflict =
                evidence.stream()
                                        .map(Event::proposedOutcome)
                                        .filter(o -> o != Outcome.UNRESOLVED)
                                        .distinct()
                                        .count()
                                > 1
                        || evidence.stream()
                                .anyMatch(
                                        e ->
                                                e.proposedOutcome() != Outcome.UNRESOLVED
                                                        && e.proposedOutcome()
                                                                != request.proposedOutcome());
        var assessment = assess(request.proposedOutcome(), request.verification(), true, conflict);
        UUID id = UUID.randomUUID();
        String report =
                encode(
                        Map.of(
                                "policy",
                                assessment,
                                "verification",
                                request.verification() == null ? Map.of() : request.verification(),
                                "rationale",
                                rationale,
                                "submissionDate",
                                Objects.toString(request.submissionDate(), "NOT_VERIFIED")));
        append(
                id,
                app,
                operation,
                "DECISION",
                "INDEPENDENT_REVIEW",
                request.proposedOutcome(),
                assessment.outcome().name(),
                rationale,
                null,
                request.verification() == null ? null : request.verification().evidenceDate(),
                hash((id + report).getBytes(StandardCharsets.UTF_8)),
                null,
                0,
                null,
                reviewerId,
                latest,
                request.evidenceIds(),
                report);
        if (assessment.outcome() == Outcome.CONFIRMED_SUBMITTED) {
            lifecycle.record(app, request.submissionDate(), id);
        }
        return events(app, operation).getLast();
    }

    private void requireHistorical(Long app, UUID id) {
        jdbc.queryForObject("select id from applications where id=? for update", Long.class, app);
        var op = operation(app, id, true);
        if (!Set.of("FAILED", "INDETERMINATE").contains(op.get("state"))) {
            throw invalid(
                    "Only stopped uncertain operations can receive historical reconciliation.");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from provider_upload_operations where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING','UPLOAD_ATTEMPTED')) or exists(select 1 from application_execution_operations where application_id=? and state in ('AUTHORIZED','PREPARING','FORM_INSPECTED','RESTORING_ANSWERS','UPLOADING_DOCUMENTS','UPLOADS_VERIFIED','FINAL_FORM_VALIDATED','SUBMISSION_INITIATED'))",
                        Boolean.class,
                        app,
                        app))) {
            throw invalid(
                    "Stop and reconcile active execution before reviewing historical evidence.");
        }
    }

    public void authorizeReviewer(String token) {
        if (reviewerToken.length() < 32
                || reviewerId.isBlank()
                || token == null
                || !MessageDigest.isEqual(
                        reviewerToken.getBytes(StandardCharsets.UTF_8),
                        token.getBytes(StandardCharsets.UTF_8))) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN,
                    "Independent reviewer access is unavailable or unauthorized.");
        }
    }

    @Transactional(readOnly = true)
    public CareerMaterialStorage.StoredMaterial download(Long app, UUID operation, UUID evidence)
            throws IOException {
        operation(app, operation, false);
        var rows =
                jdbc.queryForList(
                        "select storage_key,content_sha256 from historical_reconciliation_events where id=? and operation_id=? and application_id=?",
                        evidence,
                        operation,
                        app);
        if (rows.size() != 1 || rows.getFirst().get("storage_key") == null) {
            throw invalid("Evidence attachment not found for this application.");
        }
        try (var stored = storage.read(rows.getFirst().get("storage_key").toString())) {
            byte[] bytes = stored.content().readNBytes(5242881);
            if (!hash(bytes).equals(rows.getFirst().get("content_sha256"))) {
                throw invalid("Evidence integrity verification failed.");
            }
            return new CareerMaterialStorage.StoredMaterial(
                    new ByteArrayInputStream(bytes), bytes.length);
        }
    }

    private List<Event> events(Long app, UUID op) {
        return jdbc.query(
                "select * from historical_reconciliation_events where application_id=? and operation_id=? order by created_at,id",
                (r, n) ->
                        new Event(
                                r.getObject("id", UUID.class),
                                r.getString("event_kind"),
                                r.getString("source"),
                                Outcome.valueOf(r.getString("proposed_outcome")),
                                r.getString("confirmed_outcome"),
                                r.getString("description"),
                                r.getString("source_reference"),
                                r.getObject("evidence_date", OffsetDateTime.class),
                                r.getString("content_sha256"),
                                r.getLong("byte_count"),
                                r.getString("storage_key") != null,
                                r.getString("actor"),
                                r.getObject("supersedes_id", UUID.class),
                                r.getString("assessment_json"),
                                r.getObject("created_at", OffsetDateTime.class)),
                app,
                op);
    }

    private UUID latest(Long app, UUID op) {
        var rows =
                jdbc.queryForList(
                        "select id from historical_reconciliation_events where application_id=? and operation_id=? order by created_at desc,id desc limit 1",
                        app,
                        op);
        return rows.isEmpty() ? null : (UUID) rows.getFirst().get("id");
    }

    private void append(
            UUID id,
            Long app,
            UUID op,
            String kind,
            String source,
            Outcome proposed,
            String confirmed,
            String desc,
            String ref,
            OffsetDateTime date,
            String hash,
            String key,
            long size,
            String mime,
            String actor,
            UUID previous,
            List<UUID> evidence,
            String assessment) {
        jdbc.update(
                "insert into historical_reconciliation_events(id,application_id,operation_id,event_kind,source,proposed_outcome,confirmed_outcome,description,source_reference,evidence_date,content_sha256,storage_key,byte_count,mime_type,actor,supersedes_id,evidence_ids,assessment_json,created_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::uuid[],?,clock_timestamp())",
                id,
                app,
                op,
                kind,
                source,
                proposed.name(),
                confirmed,
                desc,
                ref,
                date,
                hash,
                key,
                size,
                mime,
                actor,
                previous,
                "{" + String.join(",", evidence.stream().map(UUID::toString).toList()) + "}",
                assessment);
    }

    private tools.jackson.databind.JsonNode tree(String value) {
        try {
            return json.readTree(value);
        } catch (Exception e) {
            throw invalid("Historical scope is unavailable.");
        }
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception e) {
            throw invalid("Evidence assessment could not be recorded.");
        }
    }

    private static String detect(byte[] b) {
        if (b.length >= 5 && new String(b, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-")) {
            return "application/pdf";
        }
        if (b.length >= 8
                && Arrays.equals(
                        Arrays.copyOf(b, 8), new byte[] {(byte) 137, 80, 78, 71, 13, 10, 26, 10})) {
            return "image/png";
        }
        if (b.length >= 3 && b[0] == (byte) 255 && b[1] == (byte) 216 && b[2] == (byte) 255) {
            return "image/jpeg";
        }
        throw invalid(
                "Use a PDF, PNG or JPEG evidence file. Other records can be described without a file.");
    }

    private static String bounded(String v, int max, String message) {
        if (v == null || v.isBlank() || v.length() > max) {
            throw invalid(message);
        }
        return v.trim();
    }

    private static String boundedOptional(String v, int max) {
        if (v.length() > max) {
            throw invalid("Source reference is too long.");
        }
        return v.trim();
    }

    private static String hash(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static BusinessValidationException invalid(String message) {
        return new BusinessValidationException(message);
    }
}

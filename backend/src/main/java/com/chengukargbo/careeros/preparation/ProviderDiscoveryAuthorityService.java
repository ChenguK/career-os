package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ProviderDiscoveryDtos.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.*;

@Service
@Transactional
public class ProviderDiscoveryAuthorityService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ApplicationPreparationSessionRepository sessions;
    private final FormObservationSnapshotRepository snapshots;
    private final FormObservationService observations;

    ProviderDiscoveryAuthorityService(
            JdbcTemplate jdbc,
            ObjectMapper json,
            ApplicationPreparationSessionRepository sessions,
            FormObservationSnapshotRepository snapshots,
            FormObservationService observations) {
        this.jdbc = jdbc;
        this.json = json;
        this.sessions = sessions;
        this.snapshots = snapshots;
        this.observations = observations;
    }

    public View authorize(Long applicationId, AuthorizeRequest request) {
        if (request == null || !request.acknowledged()) {
            throw new BusinessValidationException(
                    "Discovery-only provider observation requires explicit acknowledgment");
        }
        var session =
                sessions.findById(request.preparationSessionId())
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Preparation session not found"));
        var predecessor =
                snapshots
                        .findByIdAndFormTargetApplicationId(
                                request.predecessorSnapshotId(), applicationId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Predecessor observation not found"));
        if (!session.getApplication().getId().equals(applicationId)
                || predecessor.getPreparationSession() == null
                || !predecessor.getPreparationSession().getId().equals(session.getId())) {
            throw new BusinessValidationException(
                    "Discovery lineage does not match the application");
        }
        var latest =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                        .orElseThrow();
        if (!latest.getId().equals(predecessor.getId())) {
            throw new BusinessValidationException("Discovery predecessor observation is stale");
        }
        var groups = normalizeGroups(request.authorizedGroupIds());
        int max = request.maximumStructuralInstantiations();
        if (max < 1 || max > Math.min(8, groups.size())) {
            throw new BusinessValidationException("Structural discovery bound is invalid");
        }
        expire(applicationId);
        OffsetDateTime now = OffsetDateTime.now(), expires = now.plusMinutes(15);
        Long id =
                jdbc.queryForObject(
                        "insert into provider_discovery_authorizations(application_id,preparation_session_id,predecessor_snapshot_id,authorized_group_ids_json,maximum_structural_instantiations,status,authorized_at,expires_at) values (?,?,?,?,?,'AUTHORIZED',?,?) returning id",
                        Long.class,
                        applicationId,
                        session.getId(),
                        predecessor.getId(),
                        write(groups),
                        max,
                        now,
                        expires);
        return get(id);
    }

    public View begin(Long id) {
        var row = row(id);
        if (!"AUTHORIZED".equals(row.status())) {
            throw new BusinessValidationException("Discovery authority is not available");
        }
        if (!row.expiresAt().isAfter(OffsetDateTime.now())) {
            jdbc.update(
                    "update provider_discovery_authorizations set status='EXPIRED' where id=?", id);
            throw new BusinessValidationException("Discovery authority expired");
        }
        jdbc.update(
                "update provider_discovery_authorizations set status='IN_PROGRESS',begun_at=now() where id=? and status='AUTHORIZED'",
                id);
        return get(id);
    }

    public View complete(Long id, CompleteRequest request) {
        var row = row(id);
        if (!"IN_PROGRESS".equals(row.status())) {
            throw new BusinessValidationException("Discovery authority is not in progress");
        }
        if (request == null
                || request.structuralInstantiationCount() < 0
                || request.structuralInstantiationCount() > row.maximumStructuralInstantiations()) {
            throw new BusinessValidationException(
                    "Structural discovery exceeded its authorized bound");
        }
        if (request.answerMutationCount() != 0
                || request.materialInteractionCount() != 0
                || request.submissionInteractionCount() != 0) {
            throw new BusinessValidationException(
                    "Discovery-only authority cannot record answers, materials, or submission interactions");
        }
        if (request.structuralMutationRetained() && request.revertedAndVerified()) {
            throw new BusinessValidationException("Structural mutation evidence is contradictory");
        }
        if (request.structuralEvidenceJson() == null
                || request.structuralEvidenceJson().isBlank()) {
            throw new BusinessValidationException("Structural discovery evidence is required");
        }
        var session = sessions.findById(row.preparationSessionId()).orElseThrow();
        var latest =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(
                                row.applicationId())
                        .orElseThrow();
        if (!latest.getId().equals(row.predecessorSnapshotId())) {
            throw new BusinessValidationException("Discovery predecessor observation is stale");
        }
        var successor = observations.reconcile(row.applicationId(), session, request.observation());
        jdbc.update(
                "insert into provider_discovery_results(authorization_id,predecessor_snapshot_id,successor_snapshot_id,structural_evidence_json,structural_mutation_retained,reverted_and_verified,answer_mutation_count,material_interaction_count,submission_interaction_count,observed_at) values (?,?,?,?,?,?,?,?,?,now())",
                id,
                row.predecessorSnapshotId(),
                successor.id(),
                request.structuralEvidenceJson(),
                request.structuralMutationRetained(),
                request.revertedAndVerified(),
                0,
                0,
                0);
        jdbc.update(
                "update provider_discovery_authorizations set status='COMPLETED',completed_at=now() where id=?",
                id);
        return get(id);
    }

    public View fail(Long id, String failureCode, String evidence, boolean retained) {
        var row = row(id);
        if (!Set.of("AUTHORIZED", "IN_PROGRESS").contains(row.status())) {
            throw new BusinessValidationException("Discovery authority is not active");
        }
        String code = failureCode == null ? "" : failureCode.trim();
        if (!code.matches("[A-Z0-9_]{3,100}")) {
            throw new BusinessValidationException("Discovery failure code is invalid");
        }
        if (retained && (evidence == null || evidence.isBlank())) {
            throw new BusinessValidationException(
                    "Retained structural mutation requires bounded evidence");
        }
        if (evidence != null && evidence.length() > 10000) {
            throw new BusinessValidationException("Discovery failure evidence is too large");
        }
        jdbc.update(
                "update provider_discovery_authorizations set status='FAILED',failure_code=?,failure_structural_evidence_json=?,failure_structural_mutation_retained=?,completed_at=now() where id=?",
                code,
                evidence,
                retained,
                id);
        return get(id);
    }

    public View fail(Long id, String failureCode) {
        return fail(id, failureCode, null, false);
    }

    @Transactional(readOnly = true)
    public View get(Long id) {
        var r = row(id);
        Long successor =
                jdbc.query(
                        "select successor_snapshot_id from provider_discovery_results where authorization_id=?",
                        rs -> rs.next() ? rs.getLong(1) : null,
                        id);
        return new View(
                r.id(),
                r.applicationId(),
                r.preparationSessionId(),
                r.predecessorSnapshotId(),
                r.groups(),
                r.maximumStructuralInstantiations(),
                r.status(),
                r.authorizedAt(),
                r.expiresAt(),
                successor,
                true,
                true,
                true,
                true,
                false,
                false,
                false,
                false,
                false);
    }

    private void expire(Long app) {
        jdbc.update(
                "update provider_discovery_authorizations set status='EXPIRED' where application_id=? and status='AUTHORIZED' and expires_at<=now()",
                app);
    }

    private Row row(Long id) {
        return jdbc.query(
                "select id,application_id,preparation_session_id,predecessor_snapshot_id,authorized_group_ids_json,maximum_structural_instantiations,status,authorized_at,expires_at from provider_discovery_authorizations where id=?",
                rs -> {
                    if (!rs.next()) {
                        throw new BusinessValidationException("Discovery authority not found");
                    }
                    return new Row(
                            rs.getLong(1),
                            rs.getLong(2),
                            rs.getLong(3),
                            rs.getLong(4),
                            read(rs.getString(5)),
                            rs.getInt(6),
                            rs.getString(7),
                            rs.getObject(8, OffsetDateTime.class),
                            rs.getObject(9, OffsetDateTime.class));
                },
                id);
    }

    private List<String> normalizeGroups(List<String> input) {
        if (input == null || input.isEmpty()) {
            throw new BusinessValidationException(
                    "At least one repeatable group must be authorized");
        }
        var out = new LinkedHashSet<String>();
        for (String value : input) {
            if (value == null
                    || value.isBlank()
                    || value.length() > 200
                    || !out.add(value.trim())) {
                throw new BusinessValidationException("Repeatable group authority is invalid");
            }
        }
        return List.copyOf(out);
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<String> read(String value) {
        try {
            return json.readValue(value, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private record Row(
            Long id,
            Long applicationId,
            Long preparationSessionId,
            Long predecessorSnapshotId,
            List<String> groups,
            int maximumStructuralInstantiations,
            String status,
            OffsetDateTime authorizedAt,
            OffsetDateTime expiresAt) {}
}

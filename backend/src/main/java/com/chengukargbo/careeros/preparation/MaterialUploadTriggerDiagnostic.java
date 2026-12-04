package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.MaterialUploadTriggerDiagnosticDtos.*;

import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.*;

@Entity
@Table(name = "material_upload_trigger_diagnostics")
class MaterialUploadTriggerDiagnostic {
    enum Transition {
        CONTROL_STABLE,
        CONTROL_REPLACED,
        CONTROL_DISCONNECTED_NO_REPLACEMENT,
        CONTROL_BECAME_AMBIGUOUS,
        CONTROL_STATE_INDETERMINATE
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "upload_result_id")
    private MaterialUploadResult uploadResult;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "upload_authorization_id")
    private MaterialUploadAuthorization authorization;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "provider_verification_id")
    private MaterialUploadProviderVerification providerVerification;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(name = "career_material_id", nullable = false)
    private Long materialId;

    @Column(nullable = false, length = 30)
    private String provider;

    @Column(name = "external_id", nullable = false, length = 200)
    private String externalId;

    @Column(name = "diagnostic_key", nullable = false, length = 64, updatable = false)
    private String diagnosticKey;

    @Column(name = "observed_at", nullable = false, updatable = false)
    private OffsetDateTime observedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "control_transition", nullable = false, length = 50)
    private Transition controlTransition;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @OneToMany(mappedBy = "diagnostic", cascade = CascadeType.ALL, orphanRemoval = false)
    @OrderBy("sequenceNumber ASC")
    private List<MaterialUploadTriggerSample> samples = new ArrayList<>();

    @OneToMany(mappedBy = "diagnostic", cascade = CascadeType.ALL, orphanRemoval = false)
    @OrderBy("sequenceNumber ASC")
    private List<MaterialUploadTriggerEvent> events = new ArrayList<>();

    @OneToMany(mappedBy = "diagnostic", cascade = CascadeType.ALL, orphanRemoval = false)
    @OrderBy("sequenceNumber ASC")
    private List<MaterialUploadMutationCandidate> mutationCandidates = new ArrayList<>();

    protected MaterialUploadTriggerDiagnostic() {}

    MaterialUploadTriggerDiagnostic(
            MaterialUploadResult result,
            MaterialUploadAuthorization authorization,
            MaterialUploadProviderVerification verification,
            String key,
            OffsetDateTime observedAt,
            Transition transition,
            List<Sample> samples,
            List<Event> events,
            List<MutationCandidate> candidates) {
        uploadResult = result;
        this.authorization = authorization;
        providerVerification = verification;
        applicationId = result.getApplicationId();
        sessionId = result.getSessionId();
        snapshotId = result.getSnapshotId();
        materialId = result.getMaterialId();
        provider = result.getProvider();
        externalId = result.getExternalId();
        diagnosticKey = key;
        this.observedAt = observedAt;
        controlTransition = transition;
        createdAt = OffsetDateTime.now();
        samples.forEach(value -> this.samples.add(new MaterialUploadTriggerSample(this, value)));
        events.forEach(value -> this.events.add(new MaterialUploadTriggerEvent(this, value)));
        candidates.forEach(
                value -> mutationCandidates.add(new MaterialUploadMutationCandidate(this, value)));
    }

    Long getId() {
        return id;
    }

    Long getResultId() {
        return uploadResult.getId();
    }

    Long getAuthorizationId() {
        return authorization.getId();
    }

    Long getVerificationId() {
        return providerVerification.getId();
    }

    Long getApplicationId() {
        return applicationId;
    }

    Long getSessionId() {
        return sessionId;
    }

    Long getSnapshotId() {
        return snapshotId;
    }

    Long getMaterialId() {
        return materialId;
    }

    String getProvider() {
        return provider;
    }

    String getExternalId() {
        return externalId;
    }

    String getDiagnosticKey() {
        return diagnosticKey;
    }

    OffsetDateTime getObservedAt() {
        return observedAt;
    }

    Transition getControlTransition() {
        return controlTransition;
    }

    OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    List<MaterialUploadTriggerSample> getSamples() {
        return samples;
    }

    List<MaterialUploadTriggerEvent> getEvents() {
        return events;
    }

    List<MaterialUploadMutationCandidate> getMutationCandidates() {
        return mutationCandidates;
    }
}

@Entity
@Table(name = "material_upload_trigger_samples")
class MaterialUploadTriggerSample {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "diagnostic_id")
    private MaterialUploadTriggerDiagnostic diagnostic;

    @Column(name = "sequence_number", nullable = false)
    private int sequenceNumber;

    @Column(name = "sample_phase", nullable = false, length = 40)
    private String phase;

    @Column(name = "exact_candidate_count", nullable = false)
    private int exactCandidateCount;

    @Column(name = "original_connected", nullable = false)
    private boolean originalConnected;

    @Column(name = "event_target_is_original")
    private Boolean eventTargetIsOriginal;

    @Column(name = "current_exact_is_original", nullable = false)
    private boolean currentExactIsOriginal;

    @Column(name = "replacement_detected", nullable = false)
    private boolean replacementDetected;

    @Column(name = "ambiguity_detected", nullable = false)
    private boolean ambiguityDetected;

    protected MaterialUploadTriggerSample() {}

    MaterialUploadTriggerSample(MaterialUploadTriggerDiagnostic diagnostic, Sample value) {
        this.diagnostic = diagnostic;
        sequenceNumber = value.sequence();
        phase = value.phase();
        exactCandidateCount = value.exactCandidateCount();
        originalConnected = value.originalConnected();
        eventTargetIsOriginal = value.eventTargetIsOriginal();
        currentExactIsOriginal = value.currentExactIsOriginal();
        replacementDetected = value.replacementDetected();
        ambiguityDetected = value.ambiguityDetected();
    }

    Sample dto() {
        return new Sample(
                sequenceNumber,
                phase,
                exactCandidateCount,
                originalConnected,
                eventTargetIsOriginal,
                currentExactIsOriginal,
                replacementDetected,
                ambiguityDetected);
    }
}

@Entity
@Table(name = "material_upload_trigger_events")
class MaterialUploadTriggerEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "diagnostic_id")
    private MaterialUploadTriggerDiagnostic diagnostic;

    @Column(name = "sequence_number", nullable = false)
    private int sequenceNumber;

    @Column(name = "event_type", nullable = false, length = 60)
    private String eventType;

    @Column(name = "interaction_phase", nullable = false, length = 30)
    private String interactionPhase;

    protected MaterialUploadTriggerEvent() {}

    MaterialUploadTriggerEvent(MaterialUploadTriggerDiagnostic diagnostic, Event value) {
        this.diagnostic = diagnostic;
        sequenceNumber = value.sequence();
        eventType = value.type();
        interactionPhase = value.interactionPhase();
    }

    Event dto() {
        return new Event(sequenceNumber, eventType, interactionPhase);
    }
}

@Entity
@Table(name = "material_upload_mutation_candidates")
class MaterialUploadMutationCandidate {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "diagnostic_id")
    private MaterialUploadTriggerDiagnostic diagnostic;

    @Column(name = "sequence_number", nullable = false)
    private int sequenceNumber;

    @Column(nullable = false, length = 10)
    private String method;

    @Column(name = "sanitized_host", nullable = false, length = 100)
    private String host;

    @Column(name = "sanitized_pathname", nullable = false, length = 120)
    private String pathname;

    @Column(name = "resource_type", nullable = false, length = 10)
    private String resourceType;

    @Column(name = "request_state", nullable = false, length = 15)
    private String state;

    @Column(name = "status_code")
    private Integer status;

    @Column(name = "duration_ms", nullable = false)
    private int durationMs;

    @Column(name = "interaction_phase", nullable = false, length = 30)
    private String interactionPhase;

    protected MaterialUploadMutationCandidate() {}

    MaterialUploadMutationCandidate(
            MaterialUploadTriggerDiagnostic diagnostic, MutationCandidate value) {
        this.diagnostic = diagnostic;
        sequenceNumber = value.sequence();
        method = value.method();
        host = value.host();
        pathname = value.pathname();
        resourceType = value.resourceType();
        state = value.state();
        status = value.status();
        durationMs = value.durationMs();
        interactionPhase = value.interactionPhase();
    }

    MutationCandidate dto() {
        return new MutationCandidate(
                sequenceNumber,
                method,
                host,
                pathname,
                resourceType,
                state,
                status,
                durationMs,
                interactionPhase);
    }
}

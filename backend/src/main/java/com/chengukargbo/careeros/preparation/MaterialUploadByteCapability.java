package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "material_upload_byte_capabilities")
class MaterialUploadByteCapability {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "authorization_id")
    private MaterialUploadAuthorization authorization;

    @Column(name = "token_hash", nullable = false, length = 64, unique = true)
    private String tokenHash;

    @Column(name = "issued_at", nullable = false)
    private OffsetDateTime issuedAt;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "fetched_at")
    private OffsetDateTime fetchedAt;

    @Column(name = "human_intervention_recovery_operation_id")
    private Long humanInterventionRecoveryOperationId;

    protected MaterialUploadByteCapability() {}

    MaterialUploadByteCapability(
            MaterialUploadAuthorization authorization,
            String tokenHash,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
        this.authorization = authorization;
        this.tokenHash = tokenHash;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
    }

    void fetch(OffsetDateTime now) {
        if (fetchedAt != null) {
            throw new IllegalStateException("Material byte capability is already used");
        }
        fetchedAt = now;
    }

    void reissue(String tokenHash, OffsetDateTime issuedAt, OffsetDateTime expiresAt) {
        if (fetchedAt != null) {
            throw new IllegalStateException("Material byte capability is already used");
        }
        this.tokenHash = tokenHash;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
    }

    void bindRecoveryOperation(Long value) {
        if (humanInterventionRecoveryOperationId != null
                && !humanInterventionRecoveryOperationId.equals(value)) {
            throw new IllegalStateException("Recovery ownership is immutable");
        }
        humanInterventionRecoveryOperationId = value;
    }

    Long getId() {
        return id;
    }

    MaterialUploadAuthorization getAuthorization() {
        return authorization;
    }

    String getTokenHash() {
        return tokenHash;
    }

    OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    Long getHumanInterventionRecoveryOperationId() {
        return humanInterventionRecoveryOperationId;
    }

    OffsetDateTime getFetchedAt() {
        return fetchedAt;
    }
}

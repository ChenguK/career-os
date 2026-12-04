package com.chengukargbo.careeros.humanreview;

import jakarta.persistence.*;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;

@Entity
@Table(name = "provider_finalization_observations")
public class ProviderFinalizationObservation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "supervised_browser_session_id", nullable = false)
    private Long supervisedBrowserSessionId;

    @Column(name = "preparation_session_id", nullable = false)
    private Long preparationSessionId;

    @Column(nullable = false, length = 32)
    private String provider;

    @Column(name = "provider_action_identity", nullable = false, length = 160)
    private String providerActionIdentity;

    @Column(nullable = false, length = 48)
    private String classification;

    @Column(name = "control_count", nullable = false)
    private int controlCount;

    @Column(nullable = false)
    private boolean visible;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "native_form_valid")
    private Boolean nativeFormValid;

    @Column(name = "invalid_required_control_count", nullable = false)
    private int invalidRequiredControlCount;

    @Column(name = "blocker_count", nullable = false)
    private int blockerCount;

    @Column(name = "challenge_present", nullable = false)
    private boolean challengePresent;

    @Column(name = "pending_provider_state", nullable = false)
    private boolean pendingProviderState;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "invalid_control_ids_json", nullable = false, columnDefinition = "jsonb")
    private String invalidControlIdsJson;

    @Column(name = "observed_at", nullable = false)
    private OffsetDateTime observedAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected ProviderFinalizationObservation() {}

    ProviderFinalizationObservation(
            Long applicationId,
            Long browserId,
            Long preparationId,
            String provider,
            String identity,
            String classification,
            int controlCount,
            boolean visible,
            boolean enabled,
            Boolean nativeValid,
            int invalidCount,
            int blockerCount,
            boolean challenge,
            boolean pending,
            String invalidIds,
            OffsetDateTime observedAt) {
        this.applicationId = applicationId;
        supervisedBrowserSessionId = browserId;
        preparationSessionId = preparationId;
        this.provider = provider;
        providerActionIdentity = identity;
        this.classification = classification;
        this.controlCount = controlCount;
        this.visible = visible;
        this.enabled = enabled;
        nativeFormValid = nativeValid;
        invalidRequiredControlCount = invalidCount;
        this.blockerCount = blockerCount;
        challengePresent = challenge;
        pendingProviderState = pending;
        invalidControlIdsJson = invalidIds;
        this.observedAt = observedAt;
    }

    public Long getId() {
        return id;
    }

    public Long getApplicationId() {
        return applicationId;
    }

    public String getClassification() {
        return classification;
    }

    public int getControlCount() {
        return controlCount;
    }

    public boolean isVisible() {
        return visible;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Boolean getNativeFormValid() {
        return nativeFormValid;
    }

    public int getInvalidRequiredControlCount() {
        return invalidRequiredControlCount;
    }

    public int getBlockerCount() {
        return blockerCount;
    }

    public boolean isChallengePresent() {
        return challengePresent;
    }

    public boolean isPendingProviderState() {
        return pendingProviderState;
    }

    public String getProviderActionIdentity() {
        return providerActionIdentity;
    }

    public OffsetDateTime getObservedAt() {
        return observedAt;
    }
}

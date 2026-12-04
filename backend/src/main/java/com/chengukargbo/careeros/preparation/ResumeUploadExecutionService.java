package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ResumeUploadExecutionDtos.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.security.*;
import java.time.OffsetDateTime;
import java.util.HexFormat;

@Service
@Transactional
public class ResumeUploadExecutionService {
    private static final int CAPABILITY_MINUTES = 5;
    private final MaterialUploadAuthorizationService authorizations;
    private final MaterialUploadByteCapabilityRepository capabilities;
    private final MaterialUploadResultRepository results;
    private final CareerMaterialRepository materials;
    private final CareerMaterialStorage storage;
    private final MaterialContentVerificationService verification;
    private final MaterialUploadProviderPolicyRegistry providerPolicies;
    private final com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionRepository
            browserSessions;
    private final SecureRandom random = new SecureRandom();
    private ProviderUploadOperationService uploadOperations;

    @org.springframework.beans.factory.annotation.Autowired
    void uploadOperations(
            @org.springframework.context.annotation.Lazy ProviderUploadOperationService value) {
        uploadOperations = value;
    }

    public ResumeUploadExecutionService(
            MaterialUploadAuthorizationService authorizations,
            MaterialUploadByteCapabilityRepository capabilities,
            MaterialUploadResultRepository results,
            CareerMaterialRepository materials,
            CareerMaterialStorage storage,
            MaterialContentVerificationService verification,
            MaterialUploadProviderPolicyRegistry providerPolicies,
            com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionRepository
                    browserSessions) {
        this.authorizations = authorizations;
        this.capabilities = capabilities;
        this.results = results;
        this.materials = materials;
        this.storage = storage;
        this.verification = verification;
        this.providerPolicies = providerPolicies;
        this.browserSessions = browserSessions;
    }

    public Contract contract(Long applicationId, Long authorizationId, ContractRequest request) {
        MaterialUploadAuthorization authorization =
                authorizations.requireExecution(
                        applicationId, request.sessionId(), authorizationId);
        providerPolicies.require(authorization.getProvider());
        if (!"SINGLE_FILE_UPLOAD".equals(authorization.getOperation())
                && !"RESUME_UPLOAD_ONLY".equals(authorization.getOperation())) {
            throw error("Material upload capability is unsupported");
        }
        if (results.findByAuthorizationId(authorizationId).isPresent()) {
            throw error("Resume upload authorization already has a terminal result");
        }
        verifyMaterial(authorization);
        OffsetDateTime now = OffsetDateTime.now();
        String token = token();
        String hash = hash(token);
        OffsetDateTime expiry =
                authorization.getExpiresAt().isBefore(now.plusMinutes(CAPABILITY_MINUTES))
                        ? authorization.getExpiresAt()
                        : now.plusMinutes(CAPABILITY_MINUTES);
        MaterialUploadByteCapability capability =
                capabilities.findByAuthorizationId(authorizationId).orElse(null);
        if (capability == null) {
            capability = new MaterialUploadByteCapability(authorization, hash, now, expiry);
        } else {
            capability.reissue(hash, now, expiry);
        }
        capabilities.saveAndFlush(capability);
        return new Contract(
                applicationId,
                request.sessionId(),
                authorizationId,
                authorization.getSnapshotId(),
                authorization.getSnapshotFingerprint(),
                authorization.getProvider(),
                authorization.getFormNormalizedUrl(),
                authorization.getExternalId(),
                authorization.getExpectedControlType(),
                authorization.getMaterialId(),
                authorization.getMaterialType(),
                authorization.getMaterialFileSize(),
                safeMime(authorization.getMaterialMimeType()),
                safeFilename(
                        authorization.getProviderUploadOperationId() == null
                                ? authorization.getMaterialOriginalFilename()
                                : uploadOperations.deliveryFilename(
                                        applicationId,
                                        authorization.getProviderUploadOperationId(),
                                        authorization.getMaterialId())),
                token,
                expiry,
                authorization.getMaximumUploadInteractions(),
                true,
                false,
                false,
                false,
                "PREPARE_ONLY");
    }

    public MaterialBytes bytes(Long applicationId, Long authorizationId, String token) {
        String tokenHash = hash(token);
        MaterialUploadByteCapability capability =
                capabilities
                        .findForFetch(tokenHash)
                        .orElseThrow(() -> error("Material byte capability is invalid"));
        MaterialUploadAuthorization authorization =
                authorizations.requireExecution(
                        applicationId,
                        capability.getAuthorization().getSessionId(),
                        authorizationId);
        OffsetDateTime now = OffsetDateTime.now();
        if (!capability.getAuthorization().getId().equals(authorizationId)
                || capability.getFetchedAt() != null
                || !capability.getExpiresAt().isAfter(now)) {
            throw error("Material byte capability is expired or already used");
        }
        verifyMaterial(authorization);
        try (CareerMaterialStorage.StoredMaterial stored =
                storage.read(
                        materials
                                .findById(authorization.getMaterialId())
                                .orElseThrow(
                                        () -> error("Authorized career material is unavailable"))
                                .getStorageKey())) {
            byte[] bytes = stored.content().readAllBytes();
            if (bytes.length != authorization.getMaterialFileSize()) {
                throw error("Authorized career material size changed");
            }
            capability.fetch(now);
            capabilities.saveAndFlush(capability);
            return new MaterialBytes(
                    bytes,
                    safeMime(authorization.getMaterialMimeType()),
                    safeFilename(authorization.getMaterialOriginalFilename()));
        } catch (IOException exception) {
            throw error("Authorized career material is unavailable");
        }
    }

    public void beginInteraction(
            Long applicationId, Long authorizationId, ContractRequest request) {
        var authority =
                authorizations.requireExecution(
                        applicationId, request.sessionId(), authorizationId);
        if (authority.getProviderUploadOperationId() != null) {
            uploadOperations.attempted(applicationId, authority.getProviderUploadOperationId());
        }
        authorizations.consume(authorizationId);
    }

    public ResultResponse record(Long applicationId, Long authorizationId, ResultRequest request) {
        MaterialUploadAuthorization authorization =
                authorizations.requireHistoricalIdentity(applicationId, authorizationId);
        MaterialUploadResult existing = results.findByAuthorizationId(authorizationId).orElse(null);
        if (existing != null) {
            return response(existing, authorization);
        }
        MaterialUploadResult.Status status =
                parse(request.status(), request.interactionAttempted());
        int count = request.interactionAttempted() ? 1 : 0;
        if (request.interactionAttempted()) {
            if (authorization.getConsumedAt() == null) {
                throw error("Resume upload interaction was not authorized to begin");
            }
        } else if (authorization.getConsumedAt() == null) {
            authorizations.revoke(authorizationId);
        }
        var browser =
                request.supervisedBrowserSessionId() == null
                        ? null
                        : browserSessions
                                .findByOpaqueId(request.supervisedBrowserSessionId())
                                .filter(
                                        value ->
                                                value.getApplicationId().equals(applicationId)
                                                        && value.getPreparationSessionId()
                                                                .equals(
                                                                        authorization
                                                                                .getSessionId()))
                                .orElseThrow(
                                        () ->
                                                error(
                                                        "Supervised browser lifecycle does not match upload evidence"));
        MaterialUploadResult result =
                results.saveAndFlush(
                        new MaterialUploadResult(
                                authorization,
                                status,
                                count,
                                clean(request.safeMessage()),
                                OffsetDateTime.now(),
                                browser));
        return response(result, authorization);
    }

    private void verifyMaterial(MaterialUploadAuthorization authorization) {
        CareerMaterial material =
                materials
                        .findById(authorization.getMaterialId())
                        .orElseThrow(() -> error("Authorized career material is unavailable"));
        if (!material.isActive()
                || !material.getMaterialType().name().equals(authorization.getMaterialType())
                || material.getFileSize() != authorization.getMaterialFileSize()
                || !material.getOriginalFilename()
                        .equals(authorization.getMaterialOriginalFilename())
                || !material.getUpdatedAt()
                        .toInstant()
                        .equals(authorization.getMaterialUpdatedAt().toInstant())
                || !material.getContentSha256().equals(authorization.getMaterialSha256())) {
            throw error("Authorized career material identity changed");
        }
        var checked =
                verification.verify(
                        new MaterialContentVerificationService.Expected(
                                material.getId(),
                                material.getStorageKey(),
                                material.getFileSize(),
                                material.getContentSha256()));
        if (!checked.verified()) {
            throw error("Authorized career material failed integrity verification");
        }
    }

    private static MaterialUploadResult.Status parse(String value, boolean attempted) {
        try {
            MaterialUploadResult.Status status = MaterialUploadResult.Status.valueOf(value);
            boolean requiresAttempt =
                    status
                            == MaterialUploadResult.Status
                                    .INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION;
            if (requiresAttempt && !attempted) {
                throw error("Upload result interaction evidence is inconsistent");
            }
            return status;
        } catch (IllegalArgumentException exception) {
            throw error("Unsupported resume upload result");
        }
    }

    private ResultResponse response(
            MaterialUploadResult result, MaterialUploadAuthorization authorization) {
        return new ResultResponse(
                result.getId(),
                authorization.getId(),
                result.getStatus().name(),
                result.getInteractionCount(),
                result.getSafeMessage(),
                result.getOccurredAt(),
                authorization.getConsumedAt() != null,
                authorization.getRevokedAt() != null);
    }

    private String token() {
        byte[] value = new byte[32];
        random.nextBytes(value);
        return HexFormat.of().formatHex(value);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            value.getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String safeMime(String value) {
        if ("application/pdf".equals(value)
                || "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                        .equals(value)) {
            return value;
        }
        throw error("Authorized career material type is unsupported");
    }

    private static String safeFilename(String value) {
        if (value == null
                || value.isBlank()
                || value.contains("/")
                || value.contains("\\")
                || value.contains("\r")
                || value.contains("\n")) {
            throw error("Authorized career material filename is invalid");
        }
        return value;
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String safe = value.replaceAll("[\\r\\n]+", " ").trim();
        return safe.length() > 500 ? safe.substring(0, 500) : safe;
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }

    public record MaterialBytes(byte[] bytes, String contentType, String filename) {}
}

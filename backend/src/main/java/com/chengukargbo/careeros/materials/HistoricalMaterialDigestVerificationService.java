package com.chengukargbo.careeros.materials;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.HistoricalMaterialDigestDtos.*;
import com.chengukargbo.careeros.profile.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Explicitly binds the SHA-256 of already-stored bytes to one historical
 * material version. It neither exposes bytes nor grants any ATS capability.
 */
@Service
@Transactional
public class HistoricalMaterialDigestVerificationService {
    private static final String ALGORITHM = "SHA-256";
    private final CareerMaterialRepository materials;
    private final ApplicantProfileRepository profiles;
    private final CareerMaterialStorage storage;
    private final MaterialContentVerificationService contentVerification;

    public HistoricalMaterialDigestVerificationService(
            CareerMaterialRepository materials,
            ApplicantProfileRepository profiles,
            CareerMaterialStorage storage,
            MaterialContentVerificationService contentVerification) {
        this.materials = materials;
        this.profiles = profiles;
        this.storage = storage;
        this.contentVerification = contentVerification;
    }

    @Transactional(readOnly = true)
    public StatusResponse status(Long materialId) {
        CareerMaterial material = owned(materialId);
        var status =
                !material.isActive()
                        ? MaterialContentVerificationService.Status.INACTIVE
                        : material.getContentSha256() == null
                                ? MaterialContentVerificationService.Status.DIGEST_MISSING
                                : contentVerification
                                        .verify(
                                                new MaterialContentVerificationService.Expected(
                                                        materialId,
                                                        material.getStorageKey(),
                                                        material.getFileSize(),
                                                        material.getContentSha256()))
                                        .status();
        return new StatusResponse(
                material.getId(),
                material.getMaterialType(),
                material.getFileSize(),
                material.getUpdatedAt(),
                versionIdentity(material),
                status);
    }

    public VerifyResponse verify(Long materialId, VerifyRequest expected) {
        CareerMaterial material = owned(materialId);
        validateExpected(material, expected);

        byte[] bytes;
        try (CareerMaterialStorage.StoredMaterial stored = storage.read(material.getStorageKey())) {
            if (stored.size() != material.getFileSize()) {
                throw error("Stored material size does not match the recorded material version");
            }
            bytes = stored.content().readAllBytes();
            if (bytes.length != material.getFileSize()) {
                throw error("Stored material size does not match the recorded material version");
            }
        } catch (IOException | IllegalArgumentException exception) {
            throw error("Stored material is unavailable");
        }
        String computed = sha256(bytes);
        String existing = material.getContentSha256();
        if (existing != null) {
            if (!existing.equals(computed)) {
                throw error("Stored material content does not match its verified digest");
            }
            return response(material, VerificationResult.VERIFIED_UNCHANGED, existing);
        }

        int updated =
                materials.backfillContentSha256(
                        materialId,
                        computed,
                        material.getMaterialType().name(),
                        material.getStorageKey(),
                        material.getFileSize(),
                        material.getUpdatedAt());
        if (updated != 1) {
            throw error("Career material changed during digest verification");
        }
        CareerMaterial reloaded =
                materials
                        .findById(materialId)
                        .orElseThrow(() -> error("Career material is unavailable"));
        if (!computed.equals(reloaded.getContentSha256())
                || !sameInstant(reloaded.getUpdatedAt(), expected.expectedUpdatedAt())) {
            throw error("Career material digest could not be verified after persistence");
        }
        return response(reloaded, VerificationResult.BACKFILLED, computed);
    }

    private CareerMaterial owned(Long materialId) {
        ApplicantProfile profile =
                profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .orElseThrow(() -> error("Applicant profile is unavailable"));
        CareerMaterial material =
                materials
                        .findById(materialId)
                        .orElseThrow(() -> error("Career material is unavailable"));
        if (!material.getApplicantProfile().getId().equals(profile.getId())) {
            throw error("Career material ownership does not match");
        }
        return material;
    }

    private void validateExpected(CareerMaterial material, VerifyRequest expected) {
        if (!material.isActive()) {
            throw error("Career material is inactive");
        }
        if (material.getMaterialType() != expected.expectedMaterialType()) {
            throw error("Career material type does not match");
        }
        if (!versionIdentity(material).equals(expected.expectedVersionIdentity())) {
            throw error("Career material storage/version identity does not match");
        }
        if (material.getFileSize() <= 0
                || material.getFileSize() > CareerMaterialService.MAX_FILE_SIZE
                || material.getFileSize() != expected.expectedFileSize()) {
            throw error("Career material size does not match");
        }
        if (!sameInstant(material.getUpdatedAt(), expected.expectedUpdatedAt())) {
            throw error("Career material version identity does not match");
        }
        if (material.getContentSha256() != null
                && !material.getContentSha256().matches("[0-9a-f]{64}")) {
            throw error("Career material digest metadata is invalid");
        }
    }

    private VerifyResponse response(
            CareerMaterial material, VerificationResult result, String digest) {
        return new VerifyResponse(
                material.getId(),
                material.getMaterialType(),
                result,
                ALGORITHM,
                digest,
                material.getFileSize(),
                material.getUpdatedAt());
    }

    private static boolean sameInstant(
            java.time.OffsetDateTime left, java.time.OffsetDateTime right) {
        return left != null && right != null && left.toInstant().equals(right.toInstant());
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance(ALGORITHM).digest(bytes));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    static String versionIdentity(CareerMaterial material) {
        String value =
                material.getId()
                        + "\0"
                        + material.getMaterialType()
                        + "\0"
                        + material.getStorageKey()
                        + "\0"
                        + material.getFileSize()
                        + "\0"
                        + material.getUpdatedAt().toInstant();
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

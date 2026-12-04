package com.chengukargbo.careeros.materials;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.HexFormat;

@Service
@Transactional(readOnly = true)
public class MaterialContentVerificationService {
    public enum Status {
        VERIFIED,
        MISSING,
        INACTIVE,
        DIGEST_MISSING,
        IDENTITY_MISMATCH,
        SIZE_MISMATCH,
        DIGEST_MISMATCH,
        STORAGE_MISSING,
        STORAGE_ERROR
    }

    public record Expected(Long materialId, String storageKey, long fileSize, String sha256) {}

    public record Result(Status status) {
        public boolean verified() {
            return status == Status.VERIFIED;
        }
    }

    private final CareerMaterialRepository materials;
    private final CareerMaterialStorage storage;

    public MaterialContentVerificationService(
            CareerMaterialRepository materials, CareerMaterialStorage storage) {
        this.materials = materials;
        this.storage = storage;
    }

    public Result verify(Expected expected) {
        CareerMaterial material = materials.findById(expected.materialId()).orElse(null);
        if (material == null) {
            return new Result(Status.MISSING);
        }
        if (!material.isActive()) {
            return new Result(Status.INACTIVE);
        }
        if (material.getContentSha256() == null) {
            return new Result(Status.DIGEST_MISSING);
        }
        if (!material.getStorageKey().equals(expected.storageKey())
                || material.getFileSize() != expected.fileSize()
                || !material.getContentSha256().equals(expected.sha256())) {
            return new Result(Status.IDENTITY_MISMATCH);
        }
        try (CareerMaterialStorage.StoredMaterial stored = storage.read(material.getStorageKey())) {
            if (stored.size() != expected.fileSize()) {
                return new Result(Status.SIZE_MISMATCH);
            }
            byte[] bytes = stored.content().readAllBytes();
            if (bytes.length != expected.fileSize()) {
                return new Result(Status.SIZE_MISMATCH);
            }
            String actual =
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            return new Result(
                    actual.equals(expected.sha256()) ? Status.VERIFIED : Status.DIGEST_MISMATCH);
        } catch (java.nio.file.NoSuchFileException ex) {
            return new Result(Status.STORAGE_MISSING);
        } catch (IOException ex) {
            return new Result(Status.STORAGE_ERROR);
        } catch (IllegalArgumentException ex) {
            return new Result(Status.STORAGE_ERROR);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}

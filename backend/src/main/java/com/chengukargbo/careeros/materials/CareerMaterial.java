package com.chengukargbo.careeros.materials;

import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.profile.ApplicantProfile;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "career_materials")
public class CareerMaterial {
    public enum MaterialType {
        RESUME,
        COVER_LETTER
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "applicant_profile_id", nullable = false)
    private ApplicantProfile applicantProfile;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "application_id")
    private Application application;

    @Enumerated(EnumType.STRING)
    @Column(name = "material_type", nullable = false, length = 30)
    private MaterialType materialType;

    @Column(name = "display_name", nullable = false, length = 200)
    private String displayName;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Column(name = "storage_key", nullable = false, unique = true, length = 255)
    private String storageKey;

    @Column(name = "mime_type", nullable = false, length = 120)
    private String mimeType;

    @Column(name = "file_size", nullable = false)
    private long fileSize;

    @Column(name = "content_sha256", length = 64, updatable = false)
    private String contentSha256;

    @Column(nullable = false)
    private boolean active;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(name = "target_job_family", length = 120)
    private String targetJobFamily;

    @Column(name = "target_seniority", length = 80)
    private String targetSeniority;

    @Column(name = "version_label", length = 100)
    private String versionLabel;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "artifact_scope", nullable = false, length = 30)
    private String artifactScope = "PROFILE";

    @Column(name = "generation_version")
    private Integer generationVersion;

    @Column(name = "job_context_fingerprint", length = 64)
    private String jobContextFingerprint;

    @Column(name = "instructions_fingerprint", length = 64)
    private String instructionsFingerprint;

    @Column(name = "profile_fingerprint", length = 64)
    private String profileFingerprint;

    @Column(name = "resume_fingerprint", length = 64)
    private String resumeFingerprint;

    @Column(name = "generated_text", columnDefinition = "TEXT")
    private String generatedText;

    @Column(name = "generation_lineage_json", columnDefinition = "TEXT", updatable = false)
    private String generationLineageJson;

    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    @Column(name = "deletion_reason", length = 80)
    private String deletionReason;

    @Column(name = "cleanup_pending", nullable = false)
    private boolean cleanupPending;

    protected CareerMaterial() {}

    CareerMaterial(
            ApplicantProfile profile,
            String displayName,
            String originalFilename,
            String storageKey,
            String mimeType,
            long fileSize,
            String contentSha256,
            String notes,
            String targetJobFamily,
            String targetSeniority,
            String versionLabel) {
        this.applicantProfile = profile;
        this.materialType = MaterialType.RESUME;
        this.displayName = displayName;
        this.originalFilename = originalFilename;
        this.storageKey = storageKey;
        this.mimeType = mimeType;
        this.fileSize = fileSize;
        this.contentSha256 = contentSha256;
        this.notes = notes;
        this.targetJobFamily = targetJobFamily;
        this.targetSeniority = targetSeniority;
        this.versionLabel = versionLabel;
        this.active = true;
    }

    static CareerMaterial generatedCoverLetter(
            ApplicantProfile profile,
            Application application,
            String filename,
            String mimeType,
            String storageKey,
            byte[] bytes,
            String digest,
            int version,
            String jobHash,
            String instructionsHash,
            String profileHash,
            String resumeHash,
            String text) {
        CareerMaterial value = new CareerMaterial();
        value.applicantProfile = profile;
        value.application = application;
        value.materialType = MaterialType.COVER_LETTER;
        value.displayName = "Cover Letter";
        value.originalFilename = filename;
        value.storageKey = storageKey;
        value.mimeType = mimeType;
        value.fileSize = bytes.length;
        value.contentSha256 = digest;
        value.active = true;
        value.artifactScope = "APPLICATION_GENERATED";
        value.generationVersion = version;
        value.versionLabel = "Generated v" + version;
        value.jobContextFingerprint = jobHash;
        value.instructionsFingerprint = instructionsHash;
        value.profileFingerprint = profileHash;
        value.resumeFingerprint = resumeHash;
        value.generatedText = text;
        return value;
    }

    static CareerMaterial generatedCoverLetter(
            ApplicantProfile profile,
            Application application,
            String filename,
            String storageKey,
            byte[] bytes,
            String digest,
            int version,
            String jobHash,
            String instructionsHash,
            String profileHash,
            String resumeHash,
            String text) {
        return generatedCoverLetter(
                profile,
                application,
                filename,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                storageKey,
                bytes,
                digest,
                version,
                jobHash,
                instructionsHash,
                profileHash,
                resumeHash,
                text);
    }

    static CareerMaterial humanCoverLetter(
            ApplicantProfile profile,
            Application application,
            String filename,
            String storageKey,
            byte[] bytes,
            String digest,
            String lineage) {
        CareerMaterial value = new CareerMaterial();
        value.applicantProfile = profile;
        value.application = application;
        value.materialType = MaterialType.COVER_LETTER;
        value.displayName = "Cover Letter";
        value.originalFilename = filename;
        value.storageKey = storageKey;
        value.mimeType = "application/pdf";
        value.fileSize = bytes.length;
        value.contentSha256 = digest;
        value.active = true;
        value.artifactScope = "APPLICATION_USER";
        value.versionLabel = "User authored";
        value.generationLineageJson = lineage;
        return value;
    }

    public static CareerMaterial userWritingArtifact(
            ApplicantProfile profile,
            Application application,
            String filename,
            String mimeType,
            String storageKey,
            byte[] bytes,
            String digest,
            String lineage,
            String authoritativeText) {
        CareerMaterial value = new CareerMaterial();
        value.applicantProfile = profile;
        value.application = application;
        value.materialType = MaterialType.COVER_LETTER;
        value.displayName = "Application Writing";
        value.originalFilename = filename;
        value.storageKey = storageKey;
        value.mimeType = mimeType;
        value.fileSize = bytes.length;
        value.contentSha256 = digest;
        value.active = false;
        value.artifactScope = "APPLICATION_USER";
        value.versionLabel = "User writing";
        value.generationLineageJson = lineage;
        value.generatedText = authoritativeText;
        return value;
    }

    void rename(String name) {
        displayName = name;
    }

    public void activate() {
        active = true;
    }

    public void deactivate() {
        active = false;
    }

    void generatedLineage(String json) {
        if (generationLineageJson != null) {
            throw new IllegalStateException("Generated material lineage is immutable");
        }
        generationLineageJson = json;
    }

    public String getGenerationLineageJson() {
        return generationLineageJson;
    }

    void markDeleted(String reason) {
        active = false;
        deletedAt = OffsetDateTime.now();
        deletionReason = reason;
        cleanupPending = false;
    }

    void markCleanupPending() {
        cleanupPending = true;
    }

    @PrePersist
    void create() {
        createdAt = updatedAt = OffsetDateTime.now();
    }

    @PreUpdate
    void updateTimestamp() {
        updatedAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public ApplicantProfile getApplicantProfile() {
        return applicantProfile;
    }

    public MaterialType getMaterialType() {
        return materialType;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public String getMimeType() {
        return mimeType;
    }

    public long getFileSize() {
        return fileSize;
    }

    public String getContentSha256() {
        return contentSha256;
    }

    public boolean isActive() {
        return active;
    }

    public String getNotes() {
        return notes;
    }

    public String getTargetJobFamily() {
        return targetJobFamily;
    }

    public String getTargetSeniority() {
        return targetSeniority;
    }

    public String getVersionLabel() {
        return versionLabel;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public Application getApplication() {
        return application;
    }

    public String getArtifactScope() {
        return artifactScope;
    }

    public Integer getGenerationVersion() {
        return generationVersion;
    }

    public String getJobContextFingerprint() {
        return jobContextFingerprint;
    }

    public String getInstructionsFingerprint() {
        return instructionsFingerprint;
    }

    public String getProfileFingerprint() {
        return profileFingerprint;
    }

    public String getResumeFingerprint() {
        return resumeFingerprint;
    }

    public String getGeneratedText() {
        return generatedText;
    }

    public OffsetDateTime getDeletedAt() {
        return deletedAt;
    }

    public String getDeletionReason() {
        return deletionReason;
    }

    public boolean isCleanupPending() {
        return cleanupPending;
    }

    public boolean isApplicationGenerated() {
        return "APPLICATION_GENERATED".equals(artifactScope);
    }

    public boolean isApplicationScoped() {
        return "APPLICATION_GENERATED".equals(artifactScope)
                || "APPLICATION_USER".equals(artifactScope);
    }
}

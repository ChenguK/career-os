package com.chengukargbo.careeros.resume;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "resume_extractions")
public class ResumeExtraction {
    public enum Status {
        CURRENT,
        STALE,
        FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "career_material_id", nullable = false)
    private Long careerMaterialId;

    @Column(name = "material_digest", nullable = false, length = 64)
    private String materialDigest;

    @Column(name = "material_updated_at", nullable = false)
    private OffsetDateTime materialUpdatedAt;

    @Column(name = "extraction_schema_version", nullable = false, length = 20)
    private String extractionSchemaVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "extraction_status", nullable = false)
    private Status status;

    @Column(name = "extracted_text", nullable = false, columnDefinition = "text")
    private String extractedText;

    @Column(name = "structured_json", nullable = false, columnDefinition = "text")
    private String structuredJson;

    @Column(name = "extracted_at", nullable = false)
    private OffsetDateTime extractedAt;

    @Column(name = "stale_at")
    private OffsetDateTime staleAt;

    protected ResumeExtraction() {}

    public ResumeExtraction(
            Long materialId,
            String digest,
            OffsetDateTime updated,
            String schema,
            String text,
            String json) {
        careerMaterialId = materialId;
        materialDigest = digest;
        materialUpdatedAt = updated;
        extractionSchemaVersion = schema;
        extractedText = text;
        structuredJson = json;
        status = Status.CURRENT;
        extractedAt = OffsetDateTime.now();
    }

    void rebind(OffsetDateTime updated) {
        materialUpdatedAt = updated;
        status = Status.CURRENT;
        staleAt = null;
    }

    public OffsetDateTime getMaterialUpdatedAt() {
        return materialUpdatedAt;
    }

    public Long getId() {
        return id;
    }

    public Long getCareerMaterialId() {
        return careerMaterialId;
    }

    public String getMaterialDigest() {
        return materialDigest;
    }

    public String getExtractionSchemaVersion() {
        return extractionSchemaVersion;
    }

    public Status getStatus() {
        return status;
    }

    public String getExtractedText() {
        return extractedText;
    }

    public String getStructuredJson() {
        return structuredJson;
    }

    public OffsetDateTime getExtractedAt() {
        return extractedAt;
    }

    public void stale() {
        if (status == Status.CURRENT) {
            status = Status.STALE;
            staleAt = OffsetDateTime.now();
        }
    }
}

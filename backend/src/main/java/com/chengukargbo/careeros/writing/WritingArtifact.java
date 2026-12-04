package com.chengukargbo.careeros.writing;

import com.chengukargbo.careeros.materials.CareerMaterial;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "writing_artifacts")
public class WritingArtifact {
    public enum Format {
        PDF,
        DOCX
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "writing_revision_id")
    private WritingRevision revision;

    @OneToOne(optional = false)
    @JoinColumn(name = "career_material_id")
    private CareerMaterial material;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_format", nullable = false, length = 10)
    private Format format;

    @Column(nullable = false, length = 500)
    private String filename;

    @Column(name = "mime_type", nullable = false, length = 150)
    private String mime;

    @Column(name = "byte_size", nullable = false)
    private long bytes;

    @Column(nullable = false, length = 64)
    private String sha256;

    @Column(name = "renderer_version", nullable = false, length = 100)
    private String rendererVersion;

    @Column(name = "selected_for_application", nullable = false)
    private boolean selected;

    @Column(name = "generated_at", nullable = false)
    private OffsetDateTime generatedAt;

    protected WritingArtifact() {}

    public WritingArtifact(
            WritingRevision revision,
            CareerMaterial material,
            Format format,
            String filename,
            String mime,
            long bytes,
            String sha,
            String renderer) {
        this.revision = revision;
        this.material = material;
        this.format = format;
        this.filename = filename;
        this.mime = mime;
        this.bytes = bytes;
        sha256 = sha;
        rendererVersion = renderer;
        generatedAt = OffsetDateTime.now();
    }

    public void select() {
        selected = true;
        material.activate();
    }

    public void deselect() {
        selected = false;
        material.deactivate();
    }

    public Long getId() {
        return id;
    }

    public WritingRevision getRevision() {
        return revision;
    }

    public CareerMaterial getMaterial() {
        return material;
    }

    public Format getFormat() {
        return format;
    }

    public String getFilename() {
        return filename;
    }

    public String getMime() {
        return mime;
    }

    public long getBytes() {
        return bytes;
    }

    public String getSha256() {
        return sha256;
    }

    public boolean isSelected() {
        return selected;
    }
}

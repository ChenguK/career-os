package com.chengukargbo.careeros.writing;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "writing_samples")
public class WritingSample {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_key", nullable = false, length = 100)
    private String userKey;

    @OneToOne(optional = false)
    @JoinColumn(name = "writing_revision_id")
    private WritingRevision revision;

    @Column(name = "artifact_type", nullable = false, length = 50)
    private String artifactType;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(nullable = false, columnDefinition = "text")
    private String archetypes;

    @Column(nullable = false)
    private boolean approved;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    protected WritingSample() {}

    public WritingSample(WritingRevision revision, String title, String archetypes) {
        userKey = "PRIMARY";
        this.revision = revision;
        artifactType = "COVER_LETTER";
        this.title = title;
        this.archetypes = archetypes;
        approved = true;
        createdAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public WritingRevision getRevision() {
        return revision;
    }

    public String getTitle() {
        return title;
    }

    public String getArchetypes() {
        return archetypes;
    }

    public boolean isApproved() {
        return approved;
    }
}

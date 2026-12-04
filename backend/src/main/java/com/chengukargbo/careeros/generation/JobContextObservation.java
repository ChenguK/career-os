package com.chengukargbo.careeros.generation;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "job_context_observations")
public class JobContextObservation {
    @Column(name = "source_url", columnDefinition = "text")
    private String sourceUrl;

    @Column(name = "posting_url", columnDefinition = "text")
    private String postingUrl;

    @Column(name = "source_title", columnDefinition = "text")
    private String sourceTitle;

    @Column(name = "full_text", columnDefinition = "text")
    private String fullText;

    public void officialSource(OfficialJobPostingSource.Posting source) {
        sourceUrl = source.sourceUrl();
        postingUrl = source.postingUrl();
        sourceTitle = source.title();
        fullText = source.text();
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public String getPostingUrl() {
        return postingUrl;
    }

    public String getSourceTitle() {
        return sourceTitle;
    }

    public String getFullText() {
        return fullText;
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "source_fingerprint", nullable = false, length = 64)
    private String sourceFingerprint;

    @Column(name = "extraction_schema_version", nullable = false, length = 20)
    private String schemaVersion;

    @Column(name = "bounded_context_json", nullable = false, columnDefinition = "text")
    private String boundedContextJson;

    @Column(name = "observed_at", nullable = false)
    private OffsetDateTime observedAt = OffsetDateTime.now();

    protected JobContextObservation() {}

    public JobContextObservation(Long a, String f, String s, String j) {
        applicationId = a;
        sourceFingerprint = f;
        schemaVersion = s;
        boundedContextJson = j;
    }

    public JobContextObservation(Long a, String f, String s, String j, OffsetDateTime capturedAt) {
        this(a, f, s, j);
        if (capturedAt != null) {
            observedAt = capturedAt;
        }
    }

    public String getSourceFingerprint() {
        return sourceFingerprint;
    }

    public String getBoundedContextJson() {
        return boundedContextJson;
    }
}

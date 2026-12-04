package com.chengukargbo.careeros.answers;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "approved_answer_versions")
public class ApprovedAnswerVersion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "approved_answer_id", nullable = false)
    private Long approvedAnswerId;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Column(name = "answer_snapshot_json", nullable = false, columnDefinition = "text")
    private String snapshotJson;

    @Column(name = "authority_hash", nullable = false, length = 64)
    private String authorityHash;

    @Column(name = "approved_at", nullable = false)
    private OffsetDateTime approvedAt;

    @Column(name = "removed_at")
    private OffsetDateTime removedAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected ApprovedAnswerVersion() {}

    public ApprovedAnswerVersion(
            Long id, int version, String json, String hash, OffsetDateTime approved) {
        approvedAnswerId = id;
        versionNumber = version;
        snapshotJson = json;
        authorityHash = hash;
        approvedAt = approved;
    }

    public void removed() {
        removedAt = OffsetDateTime.now();
    }
}

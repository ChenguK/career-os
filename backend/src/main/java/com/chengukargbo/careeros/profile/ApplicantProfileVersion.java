package com.chengukargbo.careeros.profile;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "applicant_profile_versions")
public class ApplicantProfileVersion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "applicant_profile_id", nullable = false)
    private Long applicantProfileId;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Column(name = "authority_hash", nullable = false, length = 64)
    private String authorityHash;

    @Column(name = "profile_json", nullable = false, columnDefinition = "text")
    private String profileJson;

    @Column(name = "verified_at", nullable = false)
    private OffsetDateTime verifiedAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected ApplicantProfileVersion() {}

    public ApplicantProfileVersion(
            Long id, int version, String hash, String json, OffsetDateTime verifiedAt) {
        applicantProfileId = id;
        versionNumber = version;
        authorityHash = hash;
        profileJson = json;
        this.verifiedAt = verifiedAt;
    }

    public Long getId() {
        return id;
    }

    public int getVersionNumber() {
        return versionNumber;
    }

    public String getAuthorityHash() {
        return authorityHash;
    }
}

package com.chengukargbo.careeros.preparation;

import java.time.OffsetDateTime;
import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.materials.CareerMaterial;
import jakarta.persistence.*;

@Entity @Table(name="material_upload_authorizations")
public class MaterialUploadAuthorization {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="application_id") private Application application;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="session_id") private ApplicationPreparationSession session;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="snapshot_id") private FormObservationSnapshot snapshot;
    @Column(name="snapshot_fingerprint",nullable=false,length=64) private String snapshotFingerprint;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="preparation_approval_id") private PreparationApproval preparationApproval;
    @Column(name="approval_item_id",nullable=false) private Long approvalItemId;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="form_target_id") private ApplicationFormTarget formTarget;
    @Column(nullable=false,length=30) private String provider;
    @Column(name="external_id",nullable=false,length=200) private String externalId;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="career_material_id") private CareerMaterial material;
    @Column(name="material_type",nullable=false,length=30) private String materialType;
    @Column(name="material_storage_key",nullable=false,length=255) private String materialStorageKey;
    @Column(name="material_file_size",nullable=false) private long materialFileSize;
    @Column(name="material_sha256",nullable=false,length=64) private String materialSha256;
    @Column(name="maximum_upload_interactions",nullable=false) private int maximumUploadInteractions;
    @Column(name="authorization_source",nullable=false,length=20) private String authorizationSource;
    @Column(nullable=false,length=40) private String operation;
    @Column(name="issued_at",nullable=false) private OffsetDateTime issuedAt;
    @Column(name="expires_at",nullable=false) private OffsetDateTime expiresAt;
    @Column(name="revoked_at") private OffsetDateTime revokedAt;
    @Column(name="consumed_at") private OffsetDateTime consumedAt;
    @Column(name="upload_authorized",nullable=false) private boolean uploadAuthorized;
    @Column(name="refill_authorized",nullable=false) private boolean refillAuthorized;
    @Column(name="contextual_answer_authorized",nullable=false) private boolean contextualAnswerAuthorized;
    @Column(name="submission_authorized",nullable=false) private boolean submissionAuthorized;
    protected MaterialUploadAuthorization(){}
    // Construction remains package-private until a provider-control verification record exists.
    MaterialUploadAuthorization(Application application,ApplicationPreparationSession session,
        FormObservationSnapshot snapshot,PreparationApproval approval,Long approvalItemId,
        ApplicationFormTarget target,String provider,String externalId,CareerMaterial material,
        OffsetDateTime issuedAt,OffsetDateTime expiresAt){
        if(material.getContentSha256()==null)throw new IllegalArgumentException("Verified material digest is required");
        this.application=application;this.session=session;this.snapshot=snapshot;
        snapshotFingerprint=snapshot.getSnapshotFingerprint();preparationApproval=approval;
        this.approvalItemId=approvalItemId;formTarget=target;this.provider=provider;this.externalId=externalId;
        this.material=material;materialType=material.getMaterialType().name();materialStorageKey=material.getStorageKey();
        materialFileSize=material.getFileSize();materialSha256=material.getContentSha256();
        maximumUploadInteractions=1;authorizationSource="USER";operation="RESUME_UPLOAD_ONLY";
        this.issuedAt=issuedAt;this.expiresAt=expiresAt;uploadAuthorized=true;refillAuthorized=false;
        contextualAnswerAuthorized=false;submissionAuthorized=false;
    }
    public Long getId(){return id;} public boolean isUploadAuthorized(){return uploadAuthorized;}
    public boolean isRefillAuthorized(){return refillAuthorized;} public boolean isContextualAnswerAuthorized(){return contextualAnswerAuthorized;}
    public boolean isSubmissionAuthorized(){return submissionAuthorized;} public String getExternalId(){return externalId;}
    public String getMaterialSha256(){return materialSha256;} public int getMaximumUploadInteractions(){return maximumUploadInteractions;}
}

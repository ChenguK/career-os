package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.Application;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Immutable
@Table(name = "preparation_approvals")
public class PreparationApproval {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "application_id", nullable = false)
    private Application application;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id", nullable = false)
    private ApplicationPreparationSession session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "snapshot_id", nullable = false)
    private FormObservationSnapshot snapshot;

    @Column(name = "snapshot_fingerprint", nullable = false, length = 64)
    private String snapshotFingerprint;

    @Column(name = "schema_version", nullable = false, length = 20)
    private String schemaVersion;

    @Column(name = "plan_hash", nullable = false, length = 64)
    private String planHash;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Column(name = "approval_source", nullable = false, length = 20)
    private String approvalSource;

    @Column(name = "approved_at", nullable = false)
    private OffsetDateTime approvedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @OneToMany(mappedBy = "approval", cascade = CascadeType.ALL)
    @OrderBy("displayOrder ASC,id ASC")
    private List<PreparationApprovalItem> items = new ArrayList<>();

    protected PreparationApproval() {}

    PreparationApproval(
            Application application,
            ApplicationPreparationSession session,
            FormObservationSnapshot snapshot,
            String schemaVersion,
            String planHash,
            int versionNumber) {
        this.application = application;
        this.session = session;
        this.snapshot = snapshot;
        snapshotFingerprint = snapshot.getSnapshotFingerprint();
        this.schemaVersion = schemaVersion;
        this.planHash = planHash;
        this.versionNumber = versionNumber;
        approvalSource = "USER";
        approvedAt = createdAt = OffsetDateTime.now();
    }

    void add(PreparationApprovalItem item) {
        items.add(item);
    }

    public Long getId() {
        return id;
    }

    public Application getApplication() {
        return application;
    }

    public ApplicationPreparationSession getSession() {
        return session;
    }

    public FormObservationSnapshot getSnapshot() {
        return snapshot;
    }

    public String getSnapshotFingerprint() {
        return snapshotFingerprint;
    }

    public String getSchemaVersion() {
        return schemaVersion;
    }

    public String getPlanHash() {
        return planHash;
    }

    public int getVersionNumber() {
        return versionNumber;
    }

    public String getApprovalSource() {
        return approvalSource;
    }

    public OffsetDateTime getApprovedAt() {
        return approvedAt;
    }

    public List<PreparationApprovalItem> getItems() {
        return List.copyOf(items);
    }
}

@Entity
@Immutable
@Table(name = "preparation_approval_items")
class PreparationApprovalItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approval_id", nullable = false)
    private PreparationApproval approval;

    @Column(name = "item_kind", nullable = false, length = 20)
    private String itemKind;

    @Column(name = "external_id", nullable = false, length = 200)
    private String externalId;

    @Column(nullable = false)
    private boolean required;

    @Column(name = "input_type", nullable = false, length = 40)
    private String inputType;

    @Column(name = "mapping_state", length = 40)
    private String mappingState;

    @Column(name = "canonical_key", length = 80)
    private String canonicalKey;

    @Column(name = "authority_source", nullable = false, length = 40)
    private String authoritySource;

    @Column(name = "readiness_state", nullable = false, length = 40)
    private String readinessState;

    @Column(nullable = false)
    private boolean blocking;

    @Column(name = "approved_value", columnDefinition = "TEXT")
    private String approvedValue;

    @Column(name = "material_id")
    private Long materialId;

    @Column(name = "material_type", length = 30)
    private String materialType;

    @Column(name = "material_storage_key", length = 255)
    private String materialStorageKey;

    @Column(name = "material_file_size")
    private Long materialFileSize;

    @Column(name = "material_updated_at")
    private OffsetDateTime materialUpdatedAt;

    @Column(name = "material_sha256", length = 64)
    private String materialSha256;

    @Column(name = "material_original_filename", length = 255)
    private String materialOriginalFilename;

    @Column(name = "material_artifact_scope", length = 30)
    private String materialArtifactScope;

    @Column(name = "material_generation_version")
    private Integer materialGenerationVersion;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @OneToOne(mappedBy = "item", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private ApprovedSelectionBinding selectionBinding;

    void bindSelection(SelectionExecutionBinding binding) {
        binding.validate();
        selectionBinding = new ApprovedSelectionBinding(this, binding);
    }

    public SelectionExecutionBinding getSelectionBinding() {
        return selectionBinding == null ? null : selectionBinding.binding();
    }

    ApprovedSelectionBinding selectionEntity() {
        return selectionBinding;
    }

    protected PreparationApprovalItem() {}

    PreparationApprovalItem(
            PreparationApproval approval, PreparationApprovalService.FrozenItem item, int order) {
        this.approval = approval;
        itemKind = item.itemKind();
        externalId = item.externalId();
        required = item.required();
        inputType = item.inputType();
        mappingState = item.mappingState();
        canonicalKey = item.canonicalKey();
        authoritySource = item.authoritySource();
        readinessState = item.readinessState();
        blocking = item.blocking();
        approvedValue = item.approvedValue();
        materialId = item.materialId();
        materialType = item.materialType();
        materialStorageKey = item.materialStorageKey();
        materialFileSize = item.materialFileSize();
        materialUpdatedAt = item.materialUpdatedAt();
        materialSha256 = item.materialSha256();
        materialOriginalFilename = item.materialOriginalFilename();
        materialArtifactScope = item.materialArtifactScope();
        materialGenerationVersion = item.materialGenerationVersion();
        displayOrder = order;
    }

    public Long getId() {
        return id;
    }

    public String getItemKind() {
        return itemKind;
    }

    public String getExternalId() {
        return externalId;
    }

    public boolean isRequired() {
        return required;
    }

    public String getInputType() {
        return inputType;
    }

    public String getMappingState() {
        return mappingState;
    }

    public String getCanonicalKey() {
        return canonicalKey;
    }

    public String getAuthoritySource() {
        return authoritySource;
    }

    public String getReadinessState() {
        return readinessState;
    }

    public boolean isBlocking() {
        return blocking;
    }

    public String getApprovedValue() {
        return approvedValue;
    }

    public Long getMaterialId() {
        return materialId;
    }

    public String getMaterialType() {
        return materialType;
    }

    public String getMaterialStorageKey() {
        return materialStorageKey;
    }

    public Long getMaterialFileSize() {
        return materialFileSize;
    }

    public OffsetDateTime getMaterialUpdatedAt() {
        return materialUpdatedAt;
    }

    public String getMaterialSha256() {
        return materialSha256;
    }

    public String getMaterialOriginalFilename() {
        return materialOriginalFilename;
    }

    public String getMaterialArtifactScope() {
        return materialArtifactScope;
    }

    public Integer getMaterialGenerationVersion() {
        return materialGenerationVersion;
    }
}

@Entity
@Immutable
@Table(name = "preparation_approval_revocations")
class PreparationApprovalRevocation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approval_id", nullable = false, unique = true)
    private PreparationApproval approval;

    @Column(nullable = false, length = 20)
    private String source;

    @Column(name = "revoked_at", nullable = false)
    private OffsetDateTime revokedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected PreparationApprovalRevocation() {}

    PreparationApprovalRevocation(PreparationApproval approval) {
        this.approval = approval;
        source = "USER";
        revokedAt = createdAt = OffsetDateTime.now();
    }

    public OffsetDateTime getRevokedAt() {
        return revokedAt;
    }
}

@Entity
@Immutable
@Table(name = "approved_selection_bindings")
class ApprovedSelectionBinding {
    @Id
    @Column(name = "approval_item_id")
    private Long id;

    @MapsId
    @OneToOne
    @JoinColumn(name = "approval_item_id")
    private PreparationApprovalItem item;

    @Column(name = "binding_json", nullable = false, columnDefinition = "TEXT")
    private String value;

    protected ApprovedSelectionBinding() {}

    ApprovedSelectionBinding(PreparationApprovalItem item, SelectionExecutionBinding binding) {
        this.item = item;
        value = SelectionExecutionBinding.json(binding);
    }

    SelectionExecutionBinding binding() {
        return SelectionExecutionBinding.read(value);
    }
}

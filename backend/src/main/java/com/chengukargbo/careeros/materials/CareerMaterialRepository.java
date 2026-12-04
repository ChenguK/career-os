package com.chengukargbo.careeros.materials;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface CareerMaterialRepository extends JpaRepository<CareerMaterial, Long> {
    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from CareerMaterial m where m.id=:id")
    Optional<CareerMaterial> lockById(@Param("id") Long id);

    boolean existsByStorageKeyAndIdNotAndDeletedAtIsNull(String storageKey, Long id);

    List<CareerMaterial> findByApplicantProfileIdOrderByActiveDescDisplayNameAscIdAsc(
            Long profileId);

    List<CareerMaterial> findByApplication_IdAndMaterialTypeOrderByGenerationVersionDescIdDesc(
            Long applicationId, CareerMaterial.MaterialType type);

    Optional<CareerMaterial>
            findFirstByApplication_IdAndMaterialTypeAndActiveTrueOrderByGenerationVersionDescIdDesc(
                    Long applicationId, CareerMaterial.MaterialType type);

    /**
     * Historical digest remediation is metadata enrichment, not a new material
     * version. This compare-and-set deliberately leaves updated_at unchanged
     * because preparation approvals freeze that timestamp as version identity.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value =
                    """
        update career_materials set content_sha256=:digest
        where id=:id and content_sha256 is null and active=true
          and material_type=:materialType and storage_key=:storageKey
          and file_size=:fileSize and updated_at=:updatedAt
        """,
            nativeQuery = true)
    int backfillContentSha256(
            @Param("id") Long id,
            @Param("digest") String digest,
            @Param("materialType") String materialType,
            @Param("storageKey") String storageKey,
            @Param("fileSize") long fileSize,
            @Param("updatedAt") OffsetDateTime updatedAt);
}

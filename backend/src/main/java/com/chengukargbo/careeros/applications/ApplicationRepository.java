package com.chengukargbo.careeros.applications;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ApplicationRepository extends JpaRepository<Application, Long> {

    boolean existsByJobOpportunityId(Long jobOpportunityId);

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select application from Application application where application.id = :id")
    Optional<Application> lockForMaterialSelectionById(
            @org.springframework.data.repository.query.Param("id") Long id);

    Optional<Application> findByJobOpportunityId(Long jobOpportunityId);

    List<Application> findAllByOrderByUpdatedAtDesc();

    boolean existsByResumeMaterialId(Long materialId);

    @Query(
            value =
                    "select a.id from applications a where not exists(select 1 from tracked_entry_removals r where r.job_opportunity_id=a.job_opportunity_id) order by a.id",
            nativeQuery = true)
    List<Long> findAllIds();

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "jobOpportunity")
    @Query("select application from Application application where application.id = :id")
    Optional<Application> findWithJobOpportunityById(Long id);
}

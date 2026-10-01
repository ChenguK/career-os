package com.chengukargbo.careeros.applications;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ApplicationRepository
    extends JpaRepository<Application, Long> {

    boolean existsByJobOpportunityId(Long jobOpportunityId);

    Optional<Application> findByJobOpportunityId(Long jobOpportunityId);

    List<Application>
        findAllByOrderByUpdatedAtDesc();

    boolean existsByResumeMaterialId(Long materialId);

    @Query("select application.id from Application application order by application.id")
    List<Long> findAllIds();

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "jobOpportunity")
    @Query("select application from Application application where application.id = :id")
    Optional<Application> findWithJobOpportunityById(Long id);
}

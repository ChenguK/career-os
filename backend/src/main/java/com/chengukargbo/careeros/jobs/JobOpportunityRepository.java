package com.chengukargbo.careeros.jobs;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface JobOpportunityRepository extends JpaRepository<JobOpportunity, Long> {

    List<JobOpportunity> findAllByOrderByPriorityAscCreatedAtDesc();

    List<JobOpportunity> findAllByOrderByPriorityAscCreatedAtDescIdDesc();

    List<JobOpportunity> findByPositionTitleContainingIgnoreCaseOrderByPriorityAscCreatedAtDesc(
            String positionTitle);
}

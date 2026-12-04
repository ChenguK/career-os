package com.chengukargbo.careeros.answers;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.*;

public interface ApprovedAnswerVersionRepository
        extends JpaRepository<ApprovedAnswerVersion, Long> {
    long countByApprovedAnswerId(Long id);

    Optional<ApprovedAnswerVersion> findFirstByApprovedAnswerIdOrderByVersionNumberDesc(Long id);
}

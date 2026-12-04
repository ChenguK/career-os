package com.chengukargbo.careeros.answers;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApprovedAnswerVersionRepository
        extends JpaRepository<ApprovedAnswerVersion, Long> {
    long countByApprovedAnswerId(Long id);

    Optional<ApprovedAnswerVersion> findFirstByApprovedAnswerIdOrderByVersionNumberDesc(Long id);
}

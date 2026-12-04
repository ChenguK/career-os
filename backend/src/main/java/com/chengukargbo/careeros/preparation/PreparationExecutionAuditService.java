package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.preparation.PreparationExecutionAuthorization.Result;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class PreparationExecutionAuditService {
    private final PreparationExecutionAuthorizationRepository repository;

    PreparationExecutionAuditService(PreparationExecutionAuthorizationRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void refused(Long app, Long session, Long approval, String hash, String reason) {
        var now = java.time.OffsetDateTime.now();
        repository.saveAndFlush(
                new PreparationExecutionAuthorization(
                        app,
                        session,
                        approval,
                        null,
                        hash,
                        Result.REFUSED,
                        reason,
                        now,
                        now.plusMinutes(5)));
    }
}

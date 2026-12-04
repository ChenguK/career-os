package com.chengukargbo.careeros.narratives;

import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.narratives.ApplicationWritingPolicyEvidence.*;
import com.chengukargbo.careeros.narratives.ApplicationWritingSemantics.EmployerWritingPolicy;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

interface ApplicationWritingPolicyEvidenceRepository
        extends JpaRepository<ApplicationWritingPolicyEvidence, Long> {
    List<ApplicationWritingPolicyEvidence> findByApplicationIdOrderByObservedAtDescIdDesc(
            Long applicationId);
}

@Service
@Transactional
public class ApplicationWritingPolicyService {
    public record Resolution(
            EmployerWritingPolicy policy, String evidenceHash, Scope scope, Source source) {}

    private final ApplicationRepository applications;
    private final ApplicationWritingPolicyEvidenceRepository evidence;
    private final ApplicationWritingSemantics.WritingPolicyInterpreter interpreter;

    public ApplicationWritingPolicyService(
            ApplicationRepository applications,
            ApplicationWritingPolicyEvidenceRepository evidence,
            ApplicationWritingSemantics.WritingPolicyInterpreter interpreter) {
        this.applications = applications;
        this.evidence = evidence;
        this.interpreter = interpreter;
    }

    public Resolution record(
            Long applicationId,
            Scope scope,
            String externalControlId,
            String boundedInstruction,
            Source source) {
        if (applications.findById(applicationId).isEmpty()) {
            throw new BusinessValidationException("Application not found");
        }
        if (boundedInstruction == null
                || boundedInstruction.isBlank()
                || boundedInstruction.length() > 2000) {
            throw new BusinessValidationException("Bounded writing-policy instruction is required");
        }
        if (scope == Scope.QUESTION && (externalControlId == null || externalControlId.isBlank())) {
            throw new BusinessValidationException(
                    "Question policy requires exact external control identity");
        }
        if (scope == Scope.APPLICATION && externalControlId != null) {
            throw new BusinessValidationException(
                    "Application policy cannot target a question control");
        }
        EmployerWritingPolicy policy = interpreter.interpret(boundedInstruction);
        String hash = hash(boundedInstruction);
        var stored =
                evidence.save(
                        new ApplicationWritingPolicyEvidence(
                                applicationId, scope, externalControlId, policy, hash, source));
        return new Resolution(
                stored.getPolicy(),
                stored.getEvidenceHash(),
                stored.getScope(),
                stored.getSource());
    }

    @Transactional(readOnly = true)
    public Resolution resolve(Long applicationId, String externalControlId) {
        var values = evidence.findByApplicationIdOrderByObservedAtDescIdDesc(applicationId);
        var exact =
                values.stream()
                        .filter(
                                v ->
                                        v.getScope() == Scope.QUESTION
                                                && Objects.equals(
                                                        v.getExternalControlId(),
                                                        externalControlId))
                        .findFirst();
        var value =
                exact.or(
                                () ->
                                        values.stream()
                                                .filter(v -> v.getScope() == Scope.APPLICATION)
                                                .findFirst())
                        .orElse(null);
        return value == null
                ? new Resolution(EmployerWritingPolicy.UNKNOWN, null, null, null)
                : new Resolution(
                        value.getPolicy(),
                        value.getEvidenceHash(),
                        value.getScope(),
                        value.getSource());
    }

    private String hash(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

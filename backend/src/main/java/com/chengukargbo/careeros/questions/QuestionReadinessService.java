package com.chengukargbo.careeros.questions;

import com.chengukargbo.careeros.preparation.*;
import com.chengukargbo.careeros.questions.QuestionEnums.Status;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class QuestionReadinessService {
    private final ApplicationQuestionRepository repository;
    private final ObservedQuestionReadinessService observed;
    private final ObservedMaterialReadinessService materials;
    private final ApplicationQuestionEffectiveStateService effectiveState;

    public QuestionReadinessService(
            ApplicationQuestionRepository repository,
            ObservedQuestionReadinessService observed,
            ObservedMaterialReadinessService materials,
            ApplicationQuestionEffectiveStateService effectiveState) {
        this.repository = repository;
        this.observed = observed;
        this.materials = materials;
        this.effectiveState = effectiveState;
    }

    public Readiness assess(Long applicationId) {
        var active = observed.activeExternalIds(applicationId);
        var values =
                repository.findByApplicationIdOrderByIdAsc(applicationId).stream()
                        .filter(
                                q ->
                                        q.getExternalQuestionKey() == null
                                                || active.contains(q.getExternalQuestionKey()))
                        .toList();
        var owned =
                values.stream()
                        .map(ApplicationQuestion::getExternalQuestionKey)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        long observedUnresolved = observed.unresolvedRequired(applicationId, owned);
        long requiredUnresolved =
                values.stream()
                                .filter(ApplicationQuestion::isRequired)
                                .filter(q -> !resolved(q))
                                .count()
                        + observedUnresolved
                        + materials.unresolvedRequired(applicationId);
        long review =
                values.stream()
                        .filter(ApplicationQuestion::isRequired)
                        .filter(q -> q.getStatus() == Status.NEEDS_REVIEW && !resolved(q))
                        .count();
        long blockers = values.stream().filter(q -> q.getStatus() == Status.BLOCKED).count();
        return new Readiness(
                requiredUnresolved, review, blockers, requiredUnresolved == 0 && blockers == 0);
    }

    public Readiness assessApplicationQuestions(Long applicationId) {
        var active = observed.activeExternalIds(applicationId);
        var values =
                repository.findByApplicationIdOrderByIdAsc(applicationId).stream()
                        .filter(
                                q ->
                                        q.getExternalQuestionKey() == null
                                                || active.contains(q.getExternalQuestionKey()))
                        .toList();
        long requiredUnresolved =
                values.stream()
                        .filter(ApplicationQuestion::isRequired)
                        .filter(q -> !resolved(q))
                        .count();
        long review =
                values.stream()
                        .filter(ApplicationQuestion::isRequired)
                        .filter(q -> q.getStatus() == Status.NEEDS_REVIEW && !resolved(q))
                        .count();
        long blockers = values.stream().filter(q -> q.getStatus() == Status.BLOCKED).count();
        return new Readiness(
                requiredUnresolved, review, blockers, requiredUnresolved == 0 && blockers == 0);
    }

    private boolean resolved(ApplicationQuestion q) {
        return effectiveState.assess(q).readiness() == QuestionEnums.EffectiveReadiness.READY;
    }

    public record Readiness(
            long requiredUnresolved, long needsReview, long blockers, boolean ready) {}
}

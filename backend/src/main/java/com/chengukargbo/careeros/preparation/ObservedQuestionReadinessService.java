package com.chengukargbo.careeros.preparation;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class ObservedQuestionReadinessService {
    private final FormObservationSnapshotRepository snapshots;
    private final ObservedQuestionRepository questions;

    public ObservedQuestionReadinessService(
            FormObservationSnapshotRepository snapshots, ObservedQuestionRepository questions) {
        this.snapshots = snapshots;
        this.questions = questions;
    }

    public long unresolvedRequired(Long applicationId, Set<String> applicationQuestionExternalIds) {
        return snapshots
                .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                .map(
                        snapshot ->
                                questions
                                        .findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(
                                                snapshot.getId())
                                        .stream()
                                        .filter(ObservedQuestion::isActive)
                                        .filter(ObservedQuestion::isRequired)
                                        .filter(
                                                question ->
                                                        !applicationQuestionExternalIds.contains(
                                                                question.getExternalQuestionId()))
                                        .count())
                .orElse(0L);
    }

    public Set<String> activeExternalIds(Long applicationId) {
        return snapshots
                .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                .map(
                        snapshot ->
                                questions
                                        .findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(
                                                snapshot.getId())
                                        .stream()
                                        .filter(ObservedQuestion::isActive)
                                        .map(ObservedQuestion::getExternalQuestionId)
                                        .collect(Collectors.toUnmodifiableSet()))
                .orElse(Set.of());
    }
}

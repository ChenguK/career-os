package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class ObservedControlContractService {
    public record Option(
            String externalOptionId, String providerValue, String label, int displayOrder) {}

    public record Control(
            String externalId,
            String question,
            String answerType,
            boolean required,
            int displayOrder,
            List<Option> options) {}

    private final FormObservationSnapshotRepository snapshots;
    private final ObservedQuestionRepository questions;

    public ObservedControlContractService(
            FormObservationSnapshotRepository snapshots, ObservedQuestionRepository questions) {
        this.snapshots = snapshots;
        this.questions = questions;
    }

    private ProviderOptionSelectionResolver optionSelections =
            new ProviderOptionSelectionResolver(new tools.jackson.databind.ObjectMapper());

    @org.springframework.beans.factory.annotation.Autowired
    void optionSelections(ProviderOptionSelectionResolver value) {
        optionSelections = value;
    }

    public ProviderOptionSelectionResolver.Resolution approvedSelection(
            Long app, String externalId, String answer) {
        return optionSelections.resolve(question(app, externalId), answer);
    }

    public Control current(Long applicationId, String externalId) {
        return view(question(applicationId, externalId));
    }

    private ObservedQuestion question(Long applicationId, String externalId) {
        var snapshot =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Application requirements have not been observed"));
        return questions
                .findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(snapshot.getId())
                .stream()
                .filter(ObservedQuestion::isActive)
                .filter(question -> question.getExternalQuestionId().equals(externalId))
                .findFirst()
                .orElseThrow(
                        () ->
                                new BusinessValidationException(
                                        "Observed control contract is unavailable"));
    }

    private Control view(ObservedQuestion question) {
        var options =
                question.getOptions().stream()
                        .filter(ObservedOption::isActive)
                        .map(
                                option ->
                                        new Option(
                                                option.getExternalOptionId(),
                                                option.getOptionValue(),
                                                option.getOptionLabel(),
                                                option.getDisplayOrder()))
                        .toList();
        return new Control(
                question.getExternalQuestionId(),
                question.getQuestionText(),
                question.getAnswerType().name(),
                question.isRequired(),
                question.getDisplayOrder(),
                options);
    }
}

package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.preparation.PreparationEnums.MaterialType;
import com.chengukargbo.careeros.questions.QuestionContext;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

import java.time.OffsetDateTime;
import java.util.List;

public final class ObservationDtos {
    private ObservationDtos() {}

    public record OptionInput(
            String externalOptionId, String value, String label, int displayOrder) {}

    public enum Availability {
        AVAILABLE,
        HIDDEN,
        DISABLED
    }

    public record QuestionInput(
            String externalQuestionId,
            String questionText,
            AnswerType answerType,
            boolean required,
            String pageKey,
            int displayOrder,
            List<OptionInput> options,
            Availability availability,
            QuestionContext context,
            ApplicantFieldEvidence fieldEvidence) {
        public QuestionInput(
                String id,
                String text,
                AnswerType type,
                boolean required,
                String page,
                int order,
                List<OptionInput> options,
                Availability availability,
                QuestionContext context) {
            this(id, text, type, required, page, order, options, availability, context, null);
        }

        public QuestionInput(
                String id,
                String text,
                AnswerType type,
                boolean required,
                String page,
                int order,
                List<OptionInput> options,
                Availability availability) {
            this(id, text, type, required, page, order, options, availability, null);
        }

        public QuestionInput(
                String id,
                String text,
                AnswerType type,
                boolean required,
                String page,
                int order,
                List<OptionInput> options) {
            this(id, text, type, required, page, order, options, null);
        }

        public QuestionInput(
                String externalQuestionId,
                String questionText,
                AnswerType answerType,
                boolean required,
                int displayOrder,
                List<OptionInput> options) {
            this(
                    externalQuestionId,
                    questionText,
                    answerType,
                    required,
                    "application",
                    displayOrder,
                    options);
        }
    }

    public record FormIdentityInput(
            String normalizedFormUrl, String externalRequisitionId, String externalFormKey) {}

    public record MaterialRequirementInput(
            String externalFieldId,
            MaterialType materialType,
            String label,
            boolean required,
            String acceptTypes,
            int displayOrder,
            String pageKey,
            Availability availability) {
        public MaterialRequirementInput(
                String id,
                MaterialType type,
                String label,
                boolean required,
                String accept,
                int order,
                String page) {
            this(id, type, label, required, accept, order, page, null);
        }
    }

    public record SnapshotInput(
            FormIdentityInput identity,
            List<QuestionInput> questions,
            List<MaterialRequirementInput> materialRequirements,
            CustomObservationContract customContract,
            com.chengukargbo.careeros.generation.OfficialJobPostingSource.Posting jobContext) {
        public SnapshotInput(
                FormIdentityInput identity,
                List<QuestionInput> questions,
                List<MaterialRequirementInput> materials,
                CustomObservationContract customContract) {
            this(identity, questions, materials, customContract, null);
        }

        public SnapshotInput(
                FormIdentityInput identity,
                List<QuestionInput> questions,
                List<MaterialRequirementInput> materials) {
            this(identity, questions, materials, null);
        }

        public SnapshotInput(FormIdentityInput identity, List<QuestionInput> questions) {
            this(identity, questions, List.of());
        }
    }

    public enum Requiredness {
        REQUIRED,
        OPTIONAL,
        CONDITIONAL,
        UNKNOWN
    }

    public record ObservationCondition(
            String externalFieldId, String externalOptionId, boolean active) {}

    public record ContractControl(
            String externalId,
            Requiredness requiredness,
            ObservationCondition condition,
            String groupId,
            Boolean multiple,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    Long maxFileSize) {
        public ContractControl(
                String externalId,
                Requiredness requiredness,
                ObservationCondition condition,
                String groupId,
                Boolean multiple) {
            this(externalId, requiredness, condition, groupId, multiple, null);
        }
    }

    public record RepeatedGroup(
            String externalGroupId, List<String> childExternalIds, boolean repeatable) {}

    public record CustomObservationContract(
            String contractVersion,
            String formExternalId,
            List<ContractControl> controls,
            List<RepeatedGroup> groups,
            boolean challengePresent,
            String finalizationIdentity,
            int validationErrorCount) {}

    public record SnapshotResponse(
            Long id,
            Long preparationSessionId,
            FormIdentity formIdentity,
            int sequenceNumber,
            String fingerprint,
            OffsetDateTime observedAt,
            int activeQuestionCount,
            int inactiveQuestionCount,
            int materialRequirementCount) {
        public SnapshotResponse(
                Long id,
                Long preparationSessionId,
                FormIdentity formIdentity,
                int sequenceNumber,
                String fingerprint,
                OffsetDateTime observedAt,
                int activeQuestionCount,
                int inactiveQuestionCount) {
            this(
                    id,
                    preparationSessionId,
                    formIdentity,
                    sequenceNumber,
                    fingerprint,
                    observedAt,
                    activeQuestionCount,
                    inactiveQuestionCount,
                    0);
        }

        static SnapshotResponse from(FormObservationSnapshot snapshot) {
            int active =
                    (int)
                            snapshot.getQuestions().stream()
                                    .filter(ObservedQuestion::isActive)
                                    .count();
            return new SnapshotResponse(
                    snapshot.getId(),
                    snapshot.getPreparationSession() == null
                            ? null
                            : snapshot.getPreparationSession().getId(),
                    FormIdentity.from(snapshot.getFormTarget()),
                    snapshot.getSequenceNumber(),
                    snapshot.getSnapshotFingerprint(),
                    snapshot.getObservedAt(),
                    active,
                    snapshot.getQuestions().size() - active,
                    snapshot.getMaterialRequirements().size());
        }
    }

    public record MaterialRequirementResponse(
            Long id,
            Long snapshotId,
            String externalFieldId,
            MaterialType materialType,
            String label,
            boolean required,
            String acceptTypes,
            int displayOrder,
            String pageKey) {
        static MaterialRequirementResponse from(ObservedMaterialRequirement requirement) {
            return new MaterialRequirementResponse(
                    requirement.getId(),
                    requirement.getSnapshot().getId(),
                    requirement.getExternalFieldId(),
                    requirement.getMaterialType(),
                    requirement.getFieldLabel(),
                    requirement.isRequired(),
                    requirement.getAcceptTypes(),
                    requirement.getDisplayOrder(),
                    requirement.getPageKey());
        }
    }

    public record OptionResponse(
            Long id,
            String externalOptionId,
            String value,
            String label,
            int displayOrder,
            boolean active) {
        static OptionResponse from(ObservedOption option) {
            return new OptionResponse(
                    option.getId(), option.getExternalOptionId(),
                    option.getOptionValue(), option.getOptionLabel(),
                    option.getDisplayOrder(), option.isActive());
        }
    }

    public record QuestionResponse(
            Long id,
            Long snapshotId,
            String externalQuestionId,
            String questionText,
            AnswerType answerType,
            boolean required,
            String pageKey,
            boolean active,
            int displayOrder,
            String fingerprint,
            List<OptionResponse> options,
            QuestionContext context,
            ApplicantFieldEvidence fieldEvidence) {
        public QuestionResponse(
                Long id,
                Long snapshotId,
                String externalQuestionId,
                String text,
                AnswerType type,
                boolean required,
                String page,
                boolean active,
                int order,
                String fingerprint,
                List<OptionResponse> options,
                QuestionContext context) {
            this(
                    id,
                    snapshotId,
                    externalQuestionId,
                    text,
                    type,
                    required,
                    page,
                    active,
                    order,
                    fingerprint,
                    options,
                    context,
                    null);
        }

        public QuestionResponse(
                Long id,
                Long snapshotId,
                String externalQuestionId,
                String text,
                AnswerType type,
                boolean required,
                String page,
                boolean active,
                int order,
                String fingerprint,
                List<OptionResponse> options) {
            this(
                    id,
                    snapshotId,
                    externalQuestionId,
                    text,
                    type,
                    required,
                    page,
                    active,
                    order,
                    fingerprint,
                    options,
                    null);
        }

        static QuestionResponse from(ObservedQuestion question) {
            return new QuestionResponse(
                    question.getId(),
                    question.getSnapshot().getId(),
                    question.getExternalQuestionId(),
                    question.getQuestionText(),
                    question.getAnswerType(),
                    question.isRequired(),
                    question.getPageKey(),
                    question.isActive(),
                    question.getDisplayOrder(),
                    question.getQuestionFingerprint(),
                    question.getOptions().stream().map(OptionResponse::from).toList(),
                    question.getContext(),
                    question.getFieldEvidence());
        }
    }
}

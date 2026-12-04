package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.answers.AnswerType;
import com.chengukargbo.careeros.preparation.ApprovedFieldPlan.ValueSource;
import com.chengukargbo.careeros.preparation.FieldPreparationResult.Outcome;
import com.chengukargbo.careeros.preparation.PreparationReviewQuestion.Category;
import com.chengukargbo.careeros.questions.QuestionEnums;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public final class PreparationReviewDtos {
    private PreparationReviewDtos() {}

    public record CreateRequest(@NotEmpty List<@Valid ScreenshotInput> screenshots) {}

    public record ScreenshotInput(
            @NotBlank @Size(max = 1000) String reference,
            @Size(max = 200) String pageKey,
            @NotNull OffsetDateTime capturedAt) {}

    public record Response(
            Long id,
            Long sessionId,
            String snapshotHash,
            OffsetDateTime generatedAt,
            boolean confirmationEligible,
            List<String> completenessBlockers,
            List<Field> preparedFields,
            List<Question> unansweredQuestions,
            List<Question> blockedQuestions,
            List<Screenshot> screenshots,
            List<Material> materials,
            List<HumanProviderSection> humanProviderSections) {}

    public record Field(
            String reviewIdentity,
            String identityKind,
            String providerFieldId,
            String canonicalKey,
            AnswerType answerType,
            String textValue,
            Boolean booleanValue,
            BigDecimal numberValue,
            ValueSource source,
            Outcome outcome,
            String safeMessage,
            OffsetDateTime preparedAt) {}

    public record Question(
            Long applicationQuestionId,
            String canonicalKey,
            String questionText,
            QuestionEnums.AnswerType answerType,
            boolean required,
            QuestionEnums.Status status,
            Category category) {}

    public record Screenshot(String reference, String pageKey, OffsetDateTime capturedAt) {}

    public record Material(
            Long preparationApprovalId,
            Long preparationApprovalItemId,
            Long materialId,
            String materialType,
            String filename,
            String sha256,
            Integer generationVersion,
            Long uploadResultId,
            String uploadStatus) {}

    public record HumanProviderSection(
            Long boundaryId,
            String sectionLabel,
            String completionDisposition,
            boolean semanticContentValidated,
            boolean savedToCareerOs) {}
}

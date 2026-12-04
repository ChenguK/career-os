package com.chengukargbo.careeros.intelligence;

import java.util.*;

/** Model capability only. No provider-browser, approval, material or submission authority. */
public interface WritingIntelligenceProvider {
    enum Capability {
        KNOWLEDGE_INTERPRETER,
        ANSWER_WRITER,
        COVER_LETTER_WRITER,
        WRITING_CRITIC,
        SEMANTIC_WRITING_IMPROVEMENTS,
        TARGETED_PASSAGE_REPAIR
    }

    record Evidence(String id, String kind, String text, EvidenceSource source, AnswerField field) {
        public Evidence(String id, String kind, String text) {
            this(id, kind, text, null, null);
        }

        public Evidence(String id, String kind, String text, EvidenceSource source) {
            this(id, kind, text, source, null);
        }
    }

    record EvidenceSource(
            String title,
            String classification,
            List<String> technologies,
            String reference,
            String contentHash,
            String sourceSection,
            Integer startLine,
            Integer endLine) {}

    record AnswerField(
            String inputType,
            String instructions,
            String placeholder,
            Integer maxLength,
            String pattern,
            String inputMode,
            String aiPolicy) {}

    record Request(
            Capability capability,
            String question,
            String controlType,
            List<Evidence> evidence,
            List<Evidence> styleReferences,
            String preferences,
            String priorDraft,
            List<String> revisionInstructions,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    FactFirstAnswer.Prepared prepared) {
        public Request(
                Capability capability,
                String question,
                String controlType,
                List<Evidence> evidence,
                List<Evidence> styleReferences,
                String preferences,
                String priorDraft,
                List<String> revisionInstructions) {
            this(
                    capability,
                    question,
                    controlType,
                    evidence,
                    styleReferences,
                    preferences,
                    priorDraft,
                    revisionInstructions,
                    null);
        }
    }

    record Claim(String text, String evidenceId, String supportingQuote) {}

    record QualityReview(
            boolean grounded,
            boolean complete,
            String limitation,
            Boolean meaningfullyDifferent,
            String contextAssessment,
            List<String> contextEvidenceIds) {
        public QualityReview(
                boolean grounded,
                boolean complete,
                String limitation,
                Boolean meaningfullyDifferent) {
            this(grounded, complete, limitation, meaningfullyDifferent, null, List.of());
        }

        public QualityReview(boolean grounded, boolean complete, String limitation) {
            this(grounded, complete, limitation, null);
        }
    }

    record Result(
            String text,
            String strategy,
            List<String> selectedEvidenceIds,
            List<Claim> claims,
            List<String> criticFindings,
            boolean revisionRecommended,
            String providerResponseJson,
            QualityReview quality,
            Map<String, Long> tokenUsage) {
        public Result(
                String text,
                String strategy,
                List<String> selectedEvidenceIds,
                List<Claim> claims,
                List<String> criticFindings,
                boolean revisionRecommended,
                String providerResponseJson,
                QualityReview quality) {
            this(
                    text,
                    strategy,
                    selectedEvidenceIds,
                    claims,
                    criticFindings,
                    revisionRecommended,
                    providerResponseJson,
                    quality,
                    null);
        }

        public Result(
                String text,
                String strategy,
                List<String> selectedEvidenceIds,
                List<Claim> claims,
                List<String> criticFindings,
                boolean revisionRecommended,
                String providerResponseJson) {
            this(
                    text,
                    strategy,
                    selectedEvidenceIds,
                    claims,
                    criticFindings,
                    revisionRecommended,
                    providerResponseJson,
                    null);
        }

        public Result(
                String text,
                String strategy,
                List<String> selectedEvidenceIds,
                List<Claim> claims,
                List<String> criticFindings,
                boolean revisionRecommended) {
            this(
                    text,
                    strategy,
                    selectedEvidenceIds,
                    claims,
                    criticFindings,
                    revisionRecommended,
                    null);
        }
    }

    default Map<String, Object> requestMetadata(Request request) {
        return Map.of();
    }

    String id();

    String model();

    boolean available();

    Result generate(Request request);

    class Failure extends com.chengukargbo.careeros.common.exception.BusinessValidationException {
        private final String code;
        private final ProviderFailureDiagnostics diagnostics;
        private final String writingStage;
        private final java.time.OffsetDateTime retryAt;

        public Failure(String code, String message) {
            this(code, message, null);
        }

        public Failure(String code, String message, ProviderFailureDiagnostics diagnostics) {
            this(code, message, diagnostics, null, null);
        }

        public Failure(
                String code,
                String message,
                ProviderFailureDiagnostics diagnostics,
                String stage,
                java.time.OffsetDateTime retryAt) {
            super(message);
            this.code = code;
            this.diagnostics = diagnostics;
            this.writingStage = stage;
            this.retryAt = retryAt;
        }

        public String writingStage() {
            return writingStage;
        }

        public java.time.OffsetDateTime retryAt() {
            return retryAt;
        }

        public String code() {
            return code;
        }

        public ProviderFailureDiagnostics diagnostics() {
            return diagnostics;
        }
    }
}

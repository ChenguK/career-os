package com.chengukargbo.careeros.narratives;

import java.time.OffsetDateTime;
import java.util.List;
import com.chengukargbo.careeros.narratives.NarrativeEnums.*;

public final class NarrativeDtos {
    private NarrativeDtos() {}
    public record ClassificationRequest(String label,String prompt,boolean providerRequired) {}
    public record ClassificationResponse(SemanticCategory category,double confidence,boolean reviewRequired,
        boolean providerRequired,boolean policyRequired,boolean needsUserDecision) {}
    public record GenerationAssessment(boolean eligible,List<GenerationBlocker> blockers,String jobDescriptionHash,
        String profileAuthorityHash,String instructionsHash,String resumeAuthorityHash) {}
    public record ResponseView(Long id,Long applicationId,String externalControlId,String promptText,
        boolean providerRequired,boolean policyRequired,SemanticCategory semanticCategory,double confidence,
        String text,ResponseStatus status,OffsetDateTime generatedAt,OffsetDateTime updatedAt) {
        static ResponseView from(GeneratedApplicationResponse value){return new ResponseView(value.getId(),
            value.getApplication().getId(),value.getExternalControlId(),value.getPromptText(),value.isProviderRequired(),
            value.isPolicyRequired(),value.getSemanticCategory(),value.getClassificationConfidence(),value.getGeneratedText(),
            value.getStatus(),value.getGeneratedAt(),value.getUpdatedAt());}
    }
    public record EditRequest(String text) {}
    public record GenerateRequest(String externalControlId,String promptText,boolean providerRequired,String ephemeralJobDescription) {}
    public record SkipRequest(String externalControlId,boolean providerRequired,String reason) {}
    public record Readiness(boolean ready,String blocker,long policyRequiredCount,long satisfiedCount,long skippedCount) {}
}

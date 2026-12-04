package com.chengukargbo.careeros.generation;

import com.chengukargbo.careeros.resume.StructuredResume;

import java.util.List;

public record ApplicationGenerationContext(
        Long applicationId,
        Long profileId,
        java.time.OffsetDateTime profileVerifiedAt,
        Long resumeMaterialId,
        String resumeDigest,
        StructuredResume resume,
        List<ReusableAnswer> approvedAnswers,
        String jobContextFingerprint,
        BoundedJobContext jobContext,
        String coverLetterInstructions,
        List<String> generationRules,
        String targetQuestion,
        boolean companySpecific,
        boolean applicationScoped) {
    public record ReusableAnswer(String canonicalKey, String question, String answer) {}

    public record BoundedJobContext(
            String company,
            String role,
            List<String> responsibilities,
            List<String> qualifications,
            List<String> technologies,
            List<String> companyFacts,
            Long jobId) {
        public BoundedJobContext(
                String company,
                String role,
                List<String> responsibilities,
                List<String> qualifications,
                List<String> technologies,
                List<String> companyFacts) {
            this(company, role, responsibilities, qualifications, technologies, companyFacts, null);
        }
    }
}

package com.chengukargbo.careeros.narratives;

import org.springframework.stereotype.Component;

import java.util.Locale;

/** Provider-neutral meaning, authorship, policy, and readiness for application writing. */
public final class ApplicationWritingSemantics {
    private ApplicationWritingSemantics() {}

    public enum QuestionIntent {
        EMPLOYER_INTEREST,
        ROLE_INTEREST,
        QUALIFICATION,
        EXPERIENCE_EXAMPLE,
        TECHNICAL_EXPLANATION,
        VALUES_ALIGNMENT,
        CAREER_MOTIVATION,
        LOGISTICS,
        LEGAL_OR_ELIGIBILITY,
        DEMOGRAPHIC_OR_VOLUNTARY_DISCLOSURE,
        OTHER_NARRATIVE,
        UNKNOWN
    }

    public enum AnswerProvenance {
        USER_AUTHORED,
        AI_ASSISTED,
        AI_GENERATED,
        IMPORTED_USER_AUTHORED,
        UNKNOWN
    }

    public enum EmployerWritingPolicy {
        AI_ALLOWED,
        AI_ASSISTANCE_ALLOWED,
        USER_AUTHORED_REQUIRED,
        UNKNOWN
    }

    public enum ResponseReadiness {
        NO_RESPONSE,
        DRAFT_REQUIRES_USER_WORK,
        MISSING_EMPLOYER_CONTEXT,
        USER_AUTHORED_AWAITING_APPROVAL,
        AI_RESPONSE_AWAITING_APPROVAL,
        USER_AUTHORED_REQUIRED,
        APPROVED,
        EXPLICITLY_SKIPPED,
        BLOCKED_BY_POLICY
    }

    public enum EvidenceKind {
        EMPLOYER_FACTS,
        JOB_RESPONSIBILITIES,
        USER_INTERESTS,
        RESUME_SKILLS,
        CONCRETE_EXPERIENCE,
        EMPLOYER_VALUES
    }

    public static java.util.List<EvidenceKind> evidencePriority(QuestionIntent intent) {
        return switch (intent) {
            case EMPLOYER_INTEREST ->
                    java.util.List.of(
                            EvidenceKind.EMPLOYER_FACTS,
                            EvidenceKind.JOB_RESPONSIBILITIES,
                            EvidenceKind.USER_INTERESTS,
                            EvidenceKind.CONCRETE_EXPERIENCE);
            case ROLE_INTEREST ->
                    java.util.List.of(
                            EvidenceKind.JOB_RESPONSIBILITIES,
                            EvidenceKind.USER_INTERESTS,
                            EvidenceKind.CONCRETE_EXPERIENCE);
            case QUALIFICATION, TECHNICAL_EXPLANATION ->
                    java.util.List.of(
                            EvidenceKind.RESUME_SKILLS,
                            EvidenceKind.CONCRETE_EXPERIENCE,
                            EvidenceKind.JOB_RESPONSIBILITIES);
            case EXPERIENCE_EXAMPLE ->
                    java.util.List.of(EvidenceKind.CONCRETE_EXPERIENCE, EvidenceKind.RESUME_SKILLS);
            case VALUES_ALIGNMENT ->
                    java.util.List.of(
                            EvidenceKind.EMPLOYER_VALUES,
                            EvidenceKind.CONCRETE_EXPERIENCE,
                            EvidenceKind.USER_INTERESTS);
            default -> java.util.List.of();
        };
    }

    @Component
    public static class IntentClassifier {
        public record Result(QuestionIntent intent, double confidence) {}

        public Result classify(String value) {
            String text = normalize(value);
            if (text.isBlank()) {
                return new Result(QuestionIntent.UNKNOWN, .0);
            }
            if (has(
                    text,
                    "which of our principles",
                    "which company principle",
                    "which of our values",
                    "value resonates",
                    "principle resonates")) {
                return high(QuestionIntent.VALUES_ALIGNMENT);
            }
            if (has(
                    text,
                    "why do you want to work here",
                    "why this company",
                    "why our company",
                    "why join us",
                    "what interests you about us")) {
                return high(QuestionIntent.EMPLOYER_INTEREST);
            }
            if (has(
                    text,
                    "why this role",
                    "why this position",
                    "interested in this role",
                    "interested in this position")) {
                return high(QuestionIntent.ROLE_INTEREST);
            }
            if (has(
                    text,
                    "why are you qualified",
                    "why should we consider you",
                    "what makes you a fit",
                    "why you are a fit")) {
                return high(QuestionIntent.QUALIFICATION);
            }
            if (has(
                    text,
                    "tell us about a project",
                    "tell us about a time",
                    "describe a project",
                    "describe your experience with",
                    "give an example")) {
                return high(QuestionIntent.EXPERIENCE_EXAMPLE);
            }
            if (has(
                    text,
                    "explain your experience with",
                    "technical approach",
                    "system architecture",
                    "engineering problem",
                    "technical challenge")) {
                return high(QuestionIntent.TECHNICAL_EXPLANATION);
            }
            if (has(
                    text,
                    "looking for next",
                    "what motivates you",
                    "career goals",
                    "professional motivation")) {
                return high(QuestionIntent.CAREER_MOTIVATION);
            }
            if (has(
                    text,
                    "work authorization",
                    "authorized to work",
                    "require sponsorship",
                    "legally eligible",
                    "18 years")) {
                return high(QuestionIntent.LEGAL_OR_ELIGIBILITY);
            }
            if (has(
                    text,
                    "race",
                    "ethnicity",
                    "gender identity",
                    "veteran status",
                    "disability status",
                    "voluntary self identification")) {
                return high(QuestionIntent.DEMOGRAPHIC_OR_VOLUNTARY_DISCLOSURE);
            }
            if (has(
                    text,
                    "salary",
                    "compensation",
                    "start date",
                    "availability",
                    "relocate",
                    "travel",
                    "remote",
                    "work schedule",
                    "location")) {
                return high(QuestionIntent.LOGISTICS);
            }
            if (has(text, "additional information", "anything else", "additional comments")) {
                return new Result(QuestionIntent.OTHER_NARRATIVE, .75);
            }
            return new Result(QuestionIntent.UNKNOWN, .20);
        }

        private Result high(QuestionIntent intent) {
            return new Result(intent, .92);
        }
    }

    @Component
    public static class WritingPolicyInterpreter {
        public EmployerWritingPolicy interpret(String instruction) {
            String text = normalize(instruction);
            if (text.isBlank()) {
                return EmployerWritingPolicy.UNKNOWN;
            }
            if (has(
                    text,
                    "without ai",
                    "no ai assistance",
                    "do not use ai",
                    "don t use ai",
                    "dont use ai",
                    "ai use is prohibited",
                    "your own words",
                    "written personally",
                    "human authored")) {
                return EmployerWritingPolicy.USER_AUTHORED_REQUIRED;
            }
            if (has(text, "ai assistance is allowed", "ai assisted", "ai may assist")) {
                return EmployerWritingPolicy.AI_ASSISTANCE_ALLOWED;
            }
            if (has(
                    text,
                    "ai generated responses are allowed",
                    "ai generated writing is allowed",
                    "ai writing is allowed")) {
                return EmployerWritingPolicy.AI_ALLOWED;
            }
            return EmployerWritingPolicy.UNKNOWN;
        }
    }

    private static boolean has(String value, String... phrases) {
        for (String phrase : phrases) {
            if (value.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String value) {
        return value == null
                ? ""
                : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }
}

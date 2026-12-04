package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

import java.util.*;
import java.util.regex.Pattern;

/** Conservative, provider-neutral interpretation of an explicitly named experience topic. */
public record ExperienceQuestion(
        String topic,
        String unit,
        boolean narrative,
        boolean professional,
        boolean usage,
        Category category) {
    public ExperienceQuestion(
            String topic, String unit, boolean narrative, boolean professional, boolean usage) {
        this(
                topic,
                unit,
                narrative,
                professional,
                usage,
                professional ? Category.PROFESSIONAL : Category.HANDS_ON);
    }

    public ExperienceQuestion(String topic, String unit, boolean narrative, boolean professional) {
        this(topic, unit, narrative, professional, false);
    }

    public static Optional<ExperienceQuestion> parse(String question, AnswerType type) {
        if (type != AnswerType.TEXT
                && type != AnswerType.NUMBER
                && type != AnswerType.SINGLE_SELECT
                && type != AnswerType.BOOLEAN) {
            return Optional.empty();
        }
        String text = Objects.toString(question, "").strip().replaceAll("\\s*\\*+\\s*$", "");
        String normalized = ApplicantFactSemanticResolver.normalize(text);
        if (normalized.matches(
                ".*\\b(consent|certify|attest|disability|veteran|criminal|salary|willing|available)\\b.*")) {
            return Optional.empty();
        }
        if (normalized.matches(".*\\b(?:years)\\b.*\\b(?:months)\\b.*")
                || normalized.matches(".*\\b(?:months)\\b.*\\b(?:years)\\b.*")) {
            return Optional.empty();
        }
        boolean duration =
                normalized.matches(
                        ".*(?:how many|number of|approximately how many).*\\b(years|months)\\b.*experience.*");
        boolean projects =
                normalized.matches(
                        "(?:please )?(?:describe|explain|tell us about|summarize).*\\bprojects?\\b.*");
        boolean narrative =
                projects
                        || normalized.matches(
                                "(?:please )?(?:describe|explain|tell us about|summarize).*experience.*");
        boolean usage =
                normalized.matches(
                                "(?:have you (?:ever )?used|do you have professional experience with).*professionally.*")
                        || normalized.matches("do you have professional experience with.*");
        duration =
                duration
                        || normalized.matches(
                                "(?:years|months) of (?:professional )?experience (?:with|using|in) .*");
        if (!duration && !narrative && !usage) {
            return Optional.empty();
        }
        if (type == AnswerType.NUMBER && narrative) {
            return Optional.empty();
        }
        if ((type == AnswerType.BOOLEAN && !usage)
                || (type == AnswerType.SINGLE_SELECT && narrative)) {
            return Optional.empty();
        }
        String topic = null;
        var grouped = Pattern.compile("[—–]\\s*([^—–]+)$").matcher(text);
        if (grouped.find()) {
            topic = grouped.group(1);
        } else {
            var named =
                    Pattern.compile(
                                    "(?i)\\b(?:with|using|in)\\s+([a-z][a-z0-9+#. /-]{0,100})[?.]?$",
                                    Pattern.CASE_INSENSITIVE)
                            .matcher(text);
            if (named.find()) {
                topic = named.group(1);
            }
        }
        if (topic == null && projects) {
            var named =
                    Pattern.compile(
                                    "(?i)^(?:please )?(?:describe|explain|summarize|tell us about) (?:your )?(.+?) projects?[?.]?$")
                            .matcher(text);
            if (named.find()) {
                topic = named.group(1);
            }
        }
        if (topic == null && duration) {
            var named =
                    Pattern.compile(
                                    "(?i)(?:how many |number of |approximately how many )?(?:years|months) of (?:(?:professional|commercial|production|hands-on) )?(.+?) (?:(?:professional|commercial|production) )?experience(?: do you have)?[?.]?$")
                            .matcher(text);
            if (named.find()) {
                topic = named.group(1);
            }
        }
        if (topic == null && narrative) {
            var named =
                    Pattern.compile(
                                    "(?i)^(?:please )?(?:describe|explain|summarize|tell us about) (?:your )?(?:(?:professional|commercial|production|relevant|technical|hands-on) )*(.+?) (?:professional )?experience[?.]?$")
                            .matcher(text);
            if (named.find()) {
                topic = named.group(1);
            }
        }
        if (topic == null && usage) {
            var used =
                    Pattern.compile(
                                    "(?i)have you (?:ever )?used (.+?) professionally[?.]?$ "
                                            .strip())
                            .matcher(text);
            if (used.find()) {
                topic = used.group(1);
            }
        }
        if (topic == null) {
            return Optional.empty();
        }
        topic = topic.replaceAll("(?i) professionally[?.]?$", "").replaceAll("[?.:]+$", "").strip();
        if (topic.isBlank()
                || Set.of(
                                "professional",
                                "relevant",
                                "your",
                                "the",
                                "this",
                                "our",
                                "work",
                                "technical",
                                "a",
                                "an",
                                "recent",
                                "specific",
                                "challenging",
                                "a relevant",
                                "a recent",
                                "a technical")
                        .contains(topic.toLowerCase(Locale.ROOT))
                || !topic.equalsIgnoreCase("CI/CD")
                        && topic.matches(
                                "(?i).*(?:\\band\\b|\\bor\\b|/|,|\\bthe following\\b).*")) {
            return Optional.empty();
        }
        return Optional.of(
                new ExperienceQuestion(
                        topic,
                        normalized.contains("months") ? "MONTHS" : "YEARS",
                        narrative,
                        normalized.matches(".*\\bprofessional(?:ly)?\\b.*"),
                        usage,
                        category(text)));
    }

    /** Display/evidence scope copied from the employer wording, including combined tool names. */
    public static String requestedSubject(String question) {
        String text = Objects.toString(question, "");
        int dash = Math.max(text.lastIndexOf('—'), text.lastIndexOf('–'));
        String subject = dash >= 0 ? text.substring(dash + 1).strip() : null;
        if (subject == null) {
            var m =
                    Pattern.compile("(?i)\\b(?:with|using|in)\\s+(.+?)[?]?$ ".strip())
                            .matcher(text);
            if (m.find()) {
                subject = m.group(1).strip();
            }
        }
        if (subject == null) {
            subject = parse(question, AnswerType.TEXT).map(ExperienceQuestion::topic).orElse(null);
        }
        if (subject == null) {
            return null;
        }
        subject = subject.replaceAll("[?.]+$", "").strip();
        return subject.isBlank() || subject.length() > 120 ? null : subject;
    }

    public enum Category {
        PROFESSIONAL,
        HANDS_ON,
        COMMERCIAL,
        PROJECT
    }

    public static Category category(String question) {
        String text = question.toLowerCase(Locale.ROOT);
        if (text.matches(".*\\b(commercial|production)\\b.*")) {
            return Category.COMMERCIAL;
        }
        if (text.matches(".*\\bprojects?\\b.*") && !text.matches(".*\\bprofessional(?:ly)?\\b.*")) {
            return Category.PROJECT;
        }
        return text.matches(".*\\bprofessional(?:ly)?\\b.*")
                ? Category.PROFESSIONAL
                : Category.HANDS_ON;
    }

    public static boolean compatible(
            String question,
            com.chengukargbo.careeros.intelligence.ApplicantKnowledgeService.Experience
                    experience) {
        return compatible(category(question), experience);
    }

    public static boolean compatible(
            Category category,
            com.chengukargbo.careeros.intelligence.ApplicantKnowledgeService.Experience
                    experience) {
        return switch (category) {
            case PROFESSIONAL -> experience.professional();
            case COMMERCIAL ->
                    experience.context()
                            == com.chengukargbo.careeros.intelligence.ApplicantKnowledgeService
                                    .ExperienceContext.COMMERCIAL_PRODUCTION;
            case HANDS_ON ->
                    experience.context()
                                    == com.chengukargbo.careeros.intelligence
                                            .ApplicantKnowledgeService.ExperienceContext
                                            .UNSPECIFIED_EXPERIENCE
                            || experience.context()
                                    == com.chengukargbo.careeros.intelligence
                                            .ApplicantKnowledgeService.ExperienceContext
                                            .HANDS_ON_TOTAL;
            case PROJECT -> false; // Project evidence does not establish a duration.
        };
    }

    public static String topicKey(String value) {
        String key =
                Objects.toString(value, "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9+#.]", "");
        return switch (key) {
            case "js" -> "javascript";
            case "ts" -> "typescript";
            case "react.js", "reactjs" -> "react";
            default -> key;
        };
    }
}

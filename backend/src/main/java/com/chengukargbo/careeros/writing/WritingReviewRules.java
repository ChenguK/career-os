package com.chengukargbo.careeros.writing;

import java.util.*;
import java.util.regex.Pattern;

/** Text/structure diagnostics, not authorship attribution or semantic fact verification. */
final class WritingReviewRules {
    record Finding(String key, String message) {}

    private WritingReviewRules() {}

    static boolean substantiveBody(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        var lines = text.strip().split("\\R");
        var body = new ArrayList<String>();
        for (String raw : lines) {
            String line = raw.strip();
            if (line.matches(
                    "(?i)^(best(?: regards)?|kind regards|regards|sincerely|yours sincerely|thank you)[,!]?$")) {
                break;
            }
            if (line.isBlank() || line.matches("(?i)^(dear|hello|hi|to the hiring).*[,!:]$")) {
                continue;
            }
            if (line.matches(
                            "(?i)^(January|February|March|April|May|June|July|August|September|October|November|December) \\d{1,2},? \\d{4}$")
                    || line.matches("\\d{4}-\\d{2}-\\d{2}")) {
                continue;
            }
            if (line.matches(
                    "(?i).*(insert .*here|your (?:body|text|name)|lorem ipsum|\\[.*\\]).*")) {
                continue;
            }
            body.add(line);
        }
        return body.stream()
                .anyMatch(
                        line ->
                                line.matches(".*[\\p{L}].*")
                                        && !line.matches(
                                                "(?i)^(cover letter|application|draft|body|introduction|conclusion)[:.]?$"));
    }

    static List<Finding> inspect(String text) {
        List<Finding> findings = new ArrayList<>();
        if (text.contains("—")) {
            findings.add(
                    new Finding(
                            "EM_DASH",
                            "The text contains an em dash. Review it against your punctuation preferences; CareerOS has not changed it."));
        }
        if (Pattern.compile("\"[^\"\\n]+\"\\s*,\\s*\"[^\"\\n]+\"").matcher(text).find()) {
            findings.add(
                    new Finding(
                            "QUOTED_TECHNOLOGY_LIST",
                            "A comma-separated quoted list appears in the letter. Review whether this looks like copied structured data rather than natural prose."));
        }
        if (Pattern.compile("\"[^\"\\n]{100,}\"").matcher(text).find()) {
            findings.add(
                    new Finding(
                            "LONG_QUOTED_PASSAGE",
                            "A long quoted passage appears in the letter. Check for résumé copying and whether you want it expressed in your own words. No rewrite has been applied."));
        }
        if (Pattern.compile("(?im)^\\s*Key fit points\\s*:").matcher(text).find()) {
            findings.add(
                    new Finding(
                            "FIT_POINTS_SECTION",
                            "The letter includes a Key fit points section. Bullets are optional; review this structure against your preferred conversational letter format."));
        }
        if (Pattern.compile("(?m)^\\s*[-*]\\s+").matcher(text).results().count() > 0) {
            findings.add(
                    new Finding(
                            "BULLET_STRUCTURE",
                            "This letter contains bullets. CareerOS does not require them and has not removed them."));
        }
        if (Pattern.compile(
                        "(?i)\\b(exact stack|robust solutions|next phase of innovation|write clean, scalable code)\\b")
                .matcher(text)
                .find()) {
            findings.add(
                    new Finding(
                            "BROAD_LANGUAGE",
                            "Review broad or promotional claims against the applicant and job evidence shown alongside the letter. This lexical check cannot establish semantic support or factual correctness."));
        }
        if (Pattern.compile("\\\\[nrt]|\\\\\"").matcher(text).find()) {
            findings.add(
                    new Finding(
                            "ESCAPED_FORMATTING",
                            "Literal escape sequences may be visible in the letter. Check the document preview before approving wording."));
        }
        return List.copyOf(findings);
    }
}

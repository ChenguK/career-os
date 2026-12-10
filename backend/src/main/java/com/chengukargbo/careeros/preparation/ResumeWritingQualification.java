package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.resume.StructuredResume;

import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.regex.Pattern;

/** Positive evidence only; missing résumé evidence never establishes ineligibility. */
final class ResumeWritingQualification {
    private static final Pattern QUESTION =
            Pattern.compile(
                    "do you have (\\d+)(?: \\(?(\\d+)\\)?)? years of professional experience as a technical writer( or related writing experience)?");

    static OptionalInt years(String wording) {
        String text = ApplicantFactSemanticResolver.normalize(wording);
        var words =
                List.of(
                        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight",
                        "nine", "ten");
        for (int n = 1; n < words.size(); n++) {
            text = text.replaceFirst("^do you have " + words.get(n) + "\\b", "do you have " + n);
        }
        var match = QUESTION.matcher(text);
        if (!match.matches() || match.group(2) != null && !match.group(1).equals(match.group(2))) {
            return OptionalInt.empty();
        }
        try {
            int years = Integer.parseInt(match.group(1));
            return years > 0 && years <= 50 ? OptionalInt.of(years) : OptionalInt.empty();
        } catch (NumberFormatException invalid) {
            return OptionalInt.empty();
        }
    }

    private record Period(LocalDate start, LocalDate end) {}

    static List<StructuredResume.Employment> supporting(
            String question, StructuredResume resume, LocalDate today) {
        boolean related =
                ApplicantFactSemanticResolver.normalize(question)
                        .endsWith("or related writing experience");
        var roles = new ArrayList<StructuredResume.Employment>();
        var periods = new ArrayList<Period>();
        for (var role : resume.employment()) {
            if (role.provenance() == null || role.employer() == null || role.title() == null) {
                continue;
            }
            if (ApplicantFactSemanticResolver.normalize(
                            role.title() + " " + String.join(" ", role.responsibilities()))
                    .matches(
                            ".*\\b(volunteer|voluntary|unpaid|intern|internship|bootcamp|coursework|personal project)\\b.*")) {
                continue;
            }
            boolean writer =
                    role.title().toLowerCase(Locale.ROOT).matches(".*\\btechnical writer\\b.*");
            boolean documentation =
                    role.responsibilities().stream()
                            .map(ApplicantFactSemanticResolver::normalize)
                            .anyMatch(
                                    s ->
                                            !s.matches(".*\\b(no|not|never|without)\\b.*")
                                                    && s.matches(
                                                            ".*\\b(create|creates|created|author|authors|authored|write|writes|wrote|documented)\\b.*")
                                                    && s.matches(
                                                            ".*\\b(procedural manuals|technical documentation|recording workflows|troubleshooting steps|user guides)\\b.*"));
            if (!writer && !(related && documentation)) {
                continue;
            }
            var start = date(role.startDate(), true);
            var end =
                    role.current() && "present".equalsIgnoreCase(role.endDate())
                            ? today
                            : date(role.endDate(), false);
            if (start == null || end == null || start.isAfter(end) || end.isAfter(today)) {
                continue;
            }
            periods.add(new Period(start, end));
            roles.add(role);
        }
        periods.sort(Comparator.comparing(Period::start));
        long days = 0;
        LocalDate start = null, end = null;
        for (var period : periods) {
            if (start == null) {
                start = period.start();
                end = period.end();
            } else if (!period.start().isAfter(end)) {
                if (period.end().isAfter(end)) {
                    end = period.end();
                }
            } else {
                days += java.time.temporal.ChronoUnit.DAYS.between(start, end);
                start = period.start();
                end = period.end();
            }
        }
        if (start != null) {
            days += java.time.temporal.ChronoUnit.DAYS.between(start, end);
        }
        // 366 days per year is conservative across leap years and disjoint roles.
        return years(question).isPresent() && days >= years(question).getAsInt() * 366L
                ? List.copyOf(roles)
                : List.of();
    }

    private static LocalDate date(String value, boolean start) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException ignored) {
        }
        for (String pattern : List.of("uuuu-MM", "MMM uuuu", "MMMM uuuu")) {
            try {
                var month =
                        YearMonth.parse(
                                value.replace(".", "").trim(),
                                DateTimeFormatter.ofPattern(pattern, Locale.US));
                return start ? month.atEndOfMonth() : month.atDay(1);
            } catch (DateTimeParseException ignored) {
            }
        }
        return null;
    }
}

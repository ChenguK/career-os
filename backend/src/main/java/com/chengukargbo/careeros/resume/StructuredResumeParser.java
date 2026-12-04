package com.chengukargbo.careeros.resume;

import com.chengukargbo.careeros.resume.StructuredResume.*;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.*;

@Component
public class StructuredResumeParser {
    private static final Pattern DATES =
            Pattern.compile(
                    "(?i)([A-Za-z]{3,9}\\.?\\s+)?(19|20)\\d{2}\\s*[-–—]\\s*((([A-Za-z]{3,9}\\.?\\s+)?(19|20)\\d{2})|Present|Current)");

    public StructuredResume parse(String text) {
        String[] raw = text.replace("\r", "").split("\n");
        List<String> lines = Arrays.stream(raw).map(String::trim).toList();
        String section = "CONTACT", summary = null;
        List<Skill> skills = new ArrayList<>();
        List<Employment> jobs = new ArrayList<>();
        List<Education> education = new ArrayList<>();
        List<Project> projects = new ArrayList<>();
        List<Certification> certs = new ArrayList<>();
        String name = firstNonblank(lines),
                email = find(text, "[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}"),
                phone = find(text, "(?:(?:\\+\\d{1,3}\\s*)|(?:\\(\\d{3}\\)))(?:[\\d .()-]{7,})");
        List<String> urls = findAll(text, "https?://\\S+");
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank()) {
                continue;
            }
            String heading = heading(line);
            if (heading != null) {
                section = heading;
                continue;
            }
            Provenance p = new Provenance(i + 1, i + 1, section);
            if (section.equals("SUMMARY")) {
                summary = summary == null ? line : summary + " " + line;
            } else if (section.equals("SKILLS")) {
                String category = null, values = line;
                int colon = line.indexOf(':');
                if (colon > 0) {
                    category = line.substring(0, colon).trim();
                    values = line.substring(colon + 1);
                }
                for (String s : values.split("[,|•](?![^()]*\\))")) {
                    String value = s.trim();
                    if (!value.isEmpty()) {
                        skills.add(new Skill(value, category, p));
                    }
                }
            } else if (section.equals("EXPERIENCE") && DATES.matcher(line).find()) {
                Matcher m = DATES.matcher(line);
                m.find();
                String prefix = line.substring(0, m.start()).trim().replaceAll("[|,·]+$", "");
                String[] parts = prefix.split("\\s*[|·]\\s*|\\s{2,}");
                String employer = parts.length > 1 ? parts[0] : null,
                        title = parts.length > 1 ? parts[1] : parts[0],
                        location = parts.length > 2 ? parts[2] : null;
                int start = i;
                if (parts.length == 1) {
                    // Only an explicit tab-separated employer header can supply a multiline
                    // relationship. Do not infer an employer from arbitrary preceding prose.
                    for (int previous = i - 1; previous >= 0; previous--) {
                        String candidate = lines.get(previous);
                        if (heading(candidate) != null) {
                            break;
                        }
                        if (!DATES.matcher(candidate).find()
                                && !candidate.contains(":")
                                && candidate.contains("\t")) {
                            String[] header = candidate.split("\\t+\\s*\\t*|\\s{2,}");
                            if (header.length == 2
                                    && !header[0].isBlank()
                                    && !header[1].isBlank()) {
                                employer = header[0].trim();
                                location = header[1].trim();
                                start = previous;
                                break;
                            }
                        }
                    }
                }
                String range = m.group();
                String[] ds = range.split("\\s*[-–—]\\s*");
                List<String> bullets = new ArrayList<>();
                int end = i;
                while (end + 1 < lines.size()
                        && !lines.get(end + 1).isBlank()
                        && heading(lines.get(end + 1)) == null
                        && !DATES.matcher(lines.get(end + 1)).find()) {
                    bullets.add(lines.get(++end).replaceFirst("^[•*-]\\s*", ""));
                }
                jobs.add(
                        new Employment(
                                emptyToNull(employer),
                                emptyToNull(title),
                                emptyToNull(location),
                                ds[0],
                                ds.length > 1 ? ds[1] : null,
                                range.matches("(?i).*Present|.*Current"),
                                bullets,
                                List.of(),
                                List.of(),
                                new Provenance(start + 1, end + 1, section)));
                i = end;
            } else if (section.equals("EDUCATION")) {
                if (line.matches("\\d+")) {
                    continue;
                } // A standalone extracted page footer is not an institution.
                if (line.contains("\t")) {
                    String[] parts = line.split("\\t+\\s*\\t*|\\s{2,}");
                    String location = parts.length == 2 ? emptyToNull(parts[1]) : null;
                    String credential = null;
                    int end = i;
                    if (i + 1 < lines.size()
                            && !lines.get(i + 1).isBlank()
                            && heading(lines.get(i + 1)) == null
                            && !lines.get(i + 1).contains("\t")
                            && !lines.get(i + 1).matches("\\d+")) {
                        credential = lines.get(++end);
                    }
                    education.add(
                            new Education(
                                    parts[0].trim(),
                                    credential,
                                    null,
                                    location,
                                    null,
                                    null,
                                    new Provenance(i + 1, end + 1, section)));
                    i = end;
                } else {
                    String[] parts = line.split("\\s*[|·]\\s*|\\s{2,}");
                    education.add(
                            new Education(
                                    parts[0],
                                    parts.length > 1 ? parts[1] : null,
                                    parts.length > 2 ? parts[2] : null,
                                    null,
                                    null,
                                    null,
                                    p));
                }
            } else if (section.equals("PROJECTS")) {
                String[] parts = line.split("\\s*[|·]\\s*", 2);
                List<String> technologies =
                        parts.length > 1
                                ? Arrays.stream(parts[1].split(","))
                                        .map(String::trim)
                                        .filter(v -> !v.isBlank())
                                        .toList()
                                : List.of();
                List<String> descriptions = new ArrayList<>();
                int end = i;
                while (end + 1 < lines.size()
                        && !lines.get(end + 1).isBlank()
                        && heading(lines.get(end + 1)) == null
                        && !lines.get(end + 1).contains(" | ")) {
                    descriptions.add(lines.get(++end));
                }
                // Inline single-string descriptions remain descriptions, not inferred skills.
                if (descriptions.isEmpty() && parts.length > 1) {
                    descriptions.add(parts[1].trim());
                    technologies = List.of();
                }
                projects.add(
                        new Project(
                                parts[0].trim(),
                                descriptions.isEmpty() ? null : String.join("\n", descriptions),
                                null,
                                null,
                                technologies,
                                List.of(),
                                new Provenance(i + 1, end + 1, section)));
                i = end;
            } else if (section.equals("CERTIFICATIONS")) {
                certs.add(new Certification(line, null, null, p));
            }
        }
        return new StructuredResume(
                new Contact(
                        name,
                        email,
                        phone,
                        null,
                        urls,
                        new Provenance(1, Math.min(lines.size(), 5), "CONTACT")),
                summary,
                skills,
                jobs,
                education,
                projects,
                certs);
    }

    private String heading(String line) {
        String v = line.toUpperCase(Locale.ROOT).replaceAll("[^A-Z ]", "").trim();
        return switch (v) {
            case "SUMMARY", "PROFESSIONAL SUMMARY", "SUMMARY OF EXPERIENCE" -> "SUMMARY";
            case "SKILLS", "TECHNICAL SKILLS" -> "SKILLS";
            case "EXPERIENCE",
                            "WORK EXPERIENCE",
                            "EMPLOYMENT",
                            "EMPLOYMENT HISTORY",
                            "PROFESSIONAL EXPERIENCE" ->
                    "EXPERIENCE";
            case "EDUCATION" -> "EDUCATION";
            case "PROJECTS", "SELECTED PROJECTS", "TECHNICAL PROJECTS" -> "PROJECTS";
            case "CERTIFICATIONS", "CERTIFICATES" -> "CERTIFICATIONS";
            default -> null;
        };
    }

    private String firstNonblank(List<String> lines) {
        return lines.stream().filter(s -> !s.isBlank()).findFirst().orElse(null);
    }

    private String find(String t, String p) {
        Matcher m = Pattern.compile(p, Pattern.CASE_INSENSITIVE).matcher(t);
        return m.find() ? m.group() : null;
    }

    private List<String> findAll(String t, String p) {
        Matcher m = Pattern.compile(p).matcher(t);
        List<String> r = new ArrayList<>();
        while (m.find()) {
            r.add(m.group());
        }
        return r;
    }

    private String emptyToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}

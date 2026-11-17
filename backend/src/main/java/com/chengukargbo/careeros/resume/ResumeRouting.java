package com.chengukargbo.careeros.resume;

import java.util.*;
import java.util.regex.Pattern;

public final class ResumeRouting {
    private ResumeRouting() {}

    public static final String SOFTWARE = "Software Engineering";
    public static final String DATA = "Data Engineering";
    public static final String ADMIN = "Administrative Operations";
    public static final String PROGRAM = "Program Coordination";

    public record Profile(String primaryFamily, List<String> additionalFamilies,
                          List<String> specialties, List<String> titles) {}
    public record Suggestion(Profile profile, List<String> evidence) {}

    static String normalize(String text) {
        return Objects.toString(text, "").toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", " ")
            .replaceAll("\\bfull *stack\\b", "fullstack")
            .replaceAll("\\bfront *end\\b", "frontend")
            .replaceAll("\\bback *end\\b", "backend")
            .replaceAll("\\b(swe|software developer|software development engineer)\\b", "software engineer")
            .strip();
    }

    private static boolean has(String text, String pattern) {
        return Pattern.compile("\\b(?:" + pattern + ")\\b").matcher(text).find();
    }

    public static String family(String title, String description) {
        String role = normalize(title);
        if (has(role, "data engineer|data pipeline engineer")) return DATA;
        if (has(role, "program coordinator|simulation coordinator|program support")) return PROGRAM;
        if (has(role, "administrative|office coordinator|scheduling coordinator")) return ADMIN;
        if (has(role, "software engineer|software engineering|fullstack|frontend|backend|react developer|web developer|application developer"))
            return SOFTWARE;
        String details = normalize(description);
        if (has(role, "developer|engineer") && has(details, "data pipelines|data warehousing")
            && !has(details, "web applications|frontend")) return DATA;
        return "";
    }

    public static Suggestion suggest(StructuredResume resume) {
        List<String> families = new ArrayList<>(), specialties = new ArrayList<>(), titles = new ArrayList<>(), evidence = new ArrayList<>();
        for (var work : resume.employment()) {
            String family = family(work.title(), String.join(" ", work.responsibilities()));
            if (!family.isBlank() && !families.contains(family)) families.add(family);
            if (!family.isBlank() && work.title() != null) evidence.add("Employment: " + work.title());
        }
        for (var project : resume.projects()) {
            String detail = normalize(project.description() + " " + String.join(" ", project.technologies()));
            if (has(detail, "react|node js|web application|web applications")) {
                if (!families.contains(SOFTWARE)) families.add(SOFTWARE);
                evidence.add("Project: " + project.name());
            }
        }
        if (families.contains(SOFTWARE)) {
            titles.add("Software Engineer");
            titles.add("Software Developer");
            String work = normalize(resume.employment().stream().map(w -> w.title() + " " + String.join(" ", w.responsibilities()))
                .reduce("", (a,b) -> a + " " + b));
            if (has(work, "fullstack")) specialties.add("Full-Stack Development");
            if (has(work, "frontend")) specialties.add("Frontend Development");
            if (has(work, "backend")) specialties.add("Backend Development");
            if (resume.skills().stream().anyMatch(skill -> normalize(skill.name()).equals("react"))) titles.add("React Developer");
        }
        return new Suggestion(new Profile(families.isEmpty() ? "" : families.getFirst(),
            families.stream().skip(1).toList(), specialties, titles), evidence);
    }

    public static boolean compatibleSeniority(String preference, String title) {
        String target = seniority(preference);
        String role = seniority(title);
        return target.isEmpty() || role.isEmpty() || target.equals(role);
    }

    private static String seniority(String text) {
        String normalized = normalize(text);
        if (has(normalized, "intern|internship|junior|entry level")) return "entry";
        if (has(normalized, "mid|midlevel")) return "mid";
        if (has(normalized, "senior|sr")) return "senior";
        if (has(normalized, "staff|principal|lead")) return "advanced";
        return "";
    }

    public static int score(Profile profile, String title, String description) {
        String family = normalize(family(title, description));
        String role = normalize(title);
        if (profile.titles().stream().map(ResumeRouting::normalize).anyMatch(role::equals)) return 5;
        if (family.isEmpty()) return 0;
        int score = normalize(profile.primaryFamily()).equals(family) ? 2 :
            profile.additionalFamilies().stream().map(ResumeRouting::normalize).anyMatch(family::equals) ? 1 : 0;
        if (score > 0 && profile.specialties().stream().map(ResumeRouting::normalize)
            .map(value -> value.replaceFirst(" development$", "")).filter(value -> !value.isEmpty())
            .anyMatch(role::contains)) score += 2;
        return score;
    }
}

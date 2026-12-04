package com.chengukargbo.careeros.resume;

import java.util.*;
import java.util.regex.Pattern;

public final class ResumeRouting {
    private ResumeRouting() {}

    public static final String SOFTWARE = "Software Engineering";
    public static final String DATA = "Data Engineering";
    public static final String ADMIN = "Administrative Operations";
    public static final String PROGRAM = "Program Coordination";

    public record Profile(
            String primaryFamily,
            List<String> additionalFamilies,
            List<String> specialties,
            List<String> titles) {}

    public enum Strength {
        STRONG,
        RELATED,
        POSSIBLE
    }

    public record Recommendation(
            String family,
            String specialty,
            Strength strength,
            String reason,
            List<String> titles) {}

    public record Suggestion(
            Profile profile, List<String> evidence, List<Recommendation> recommendations) {}

    static String normalize(String text) {
        return Objects.toString(text, "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .replaceAll("\\bfull *stack\\b", "fullstack")
                .replaceAll("\\bfront *end\\b", "frontend")
                .replaceAll("\\bback *end\\b", "backend")
                .replaceAll(
                        "\\b(swe|software developer|software development engineer)\\b",
                        "software engineer")
                .strip();
    }

    private static boolean has(String text, String pattern) {
        return Pattern.compile("\\b(?:" + pattern + ")\\b").matcher(text).find();
    }

    public static String family(String title, String description) {
        String role = normalize(title);
        if (has(role, "data engineer|data pipeline engineer")) {
            return DATA;
        }
        if (has(role, "qa analyst|quality assurance|test automation")) {
            return "Software Quality Assurance";
        }
        if (has(role, "process automation|excel vba")) {
            return "Process Automation";
        }
        if (has(
                role,
                "technical operations|application support|technical support|technical implementation")) {
            return "Technical Operations";
        }
        if (has(
                role,
                "program coordinator|simulation coordinator|simulation program coordinator|program operations|training operations|program support")) {
            return PROGRAM;
        }
        if (has(role, "administrative|office coordinator|scheduling coordinator")) {
            return ADMIN;
        }
        if (has(
                role,
                "software engineer|software engineering|fullstack|frontend|backend|react developer|javascript developer|mern stack developer|web developer|web application developer|application developer")) {
            return SOFTWARE;
        }
        String details = normalize(description);
        if (has(role, "developer|engineer")
                && has(details, "data pipelines|data warehousing")
                && !has(details, "web applications|frontend")) {
            return DATA;
        }
        return "";
    }

    public static Suggestion suggest(StructuredResume resume) {
        List<String> evidence = new ArrayList<>();
        resume.employment().forEach(work -> evidence.add("Employment: " + work.title()));
        resume.projects().forEach(project -> evidence.add("Project: " + project.name()));
        resume.education()
                .forEach(
                        education ->
                                evidence.add(
                                        "Education: "
                                                + education.credential()
                                                + (education.field() == null
                                                                || education.field().isBlank()
                                                        ? ""
                                                        : " — " + education.field())));
        resume.certifications()
                .forEach(certification -> evidence.add("Certification: " + certification.name()));
        if (!resume.skills().isEmpty()) {
            evidence.add(
                    "Listed skills: "
                            + resume.skills().stream()
                                    .map(StructuredResume.Skill::name)
                                    .collect(java.util.stream.Collectors.joining(", ")));
        }

        String work =
                normalize(
                        resume.employment().stream()
                                .map(
                                        item ->
                                                item.title()
                                                        + " "
                                                        + String.join(" ", item.responsibilities())
                                                        + " "
                                                        + String.join(" ", item.technologies()))
                                .collect(java.util.stream.Collectors.joining(" ")));
        String projects =
                normalize(
                        resume.projects().stream()
                                .map(
                                        item ->
                                                item.description()
                                                        + " "
                                                        + String.join(" ", item.technologies()))
                                .collect(java.util.stream.Collectors.joining(" ")));
        String skills =
                normalize(
                        resume.skills().stream()
                                .map(StructuredResume.Skill::name)
                                .collect(java.util.stream.Collectors.joining(" ")));
        String technical = work + " " + projects;
        List<Recommendation> matches = new ArrayList<>();
        boolean softwareWork = has(work, "software engineer|mern|web application maintenance");
        boolean webProjects = has(projects, "react|node js|web applications?");
        if (softwareWork || webProjects) {
            matches.add(
                    new Recommendation(
                            SOFTWARE,
                            "Web Application Development",
                            softwareWork ? Strength.STRONG : Strength.RELATED,
                            softwareWork
                                    ? "Software development or application maintenance appears in your employment."
                                    : "Your projects show web application development.",
                            List.of(
                                    "Software Engineer",
                                    "Software Developer",
                                    "Web Developer",
                                    "Web Application Developer",
                                    "Application Developer")));
        }
        if (has(technical, "mern|fullstack")
                || has(technical, "react")
                        && has(technical, "express|fastapi")
                        && has(technical, "postgresql|mongodb")) {
            matches.add(
                    new Recommendation(
                            SOFTWARE,
                            "Full-Stack Development",
                            has(work, "mern|fullstack") ? Strength.STRONG : Strength.RELATED,
                            "Your employment or projects describe work across application layers.",
                            has(technical, "mern")
                                    ? List.of(
                                            "Full-Stack Developer",
                                            "Full-Stack Engineer",
                                            "MERN Stack Developer")
                                    : List.of("Full-Stack Developer", "Full-Stack Engineer")));
        }
        if (has(technical, "react|frontend|user interfaces?")) {
            matches.add(
                    new Recommendation(
                            SOFTWARE,
                            "Frontend Development",
                            has(work, "mern|frontend|user interfaces?")
                                    ? Strength.STRONG
                                    : Strength.RELATED,
                            "Your résumé describes interface work or frontend technology used in projects.",
                            has(technical, "react|mern")
                                    ? List.of(
                                            "Frontend Developer",
                                            "Frontend Engineer",
                                            "React Developer",
                                            "JavaScript Developer")
                                    : List.of("Frontend Developer", "Frontend Engineer")));
        }
        if (has(work, "administrative|program scheduling|scheduling coordination")) {
            matches.add(
                    new Recommendation(
                            ADMIN,
                            "Scheduling and Administration",
                            Strength.STRONG,
                            "Your employment describes administrative or scheduling responsibilities.",
                            List.of("Administrative Coordinator", "Scheduling Coordinator")));
        }
        if (has(
                work,
                "program coordination|program scheduling|simulation administrative|simulation program")) {
            boolean simulation = has(work, "simulation");
            matches.add(
                    new Recommendation(
                            PROGRAM,
                            simulation ? "Simulation Program Operations" : "Program Operations",
                            Strength.STRONG,
                            simulation
                                    ? "Your employment describes simulation program support."
                                    : "Your employment describes program scheduling or coordination.",
                            simulation
                                    ? List.of(
                                            "Program Coordinator",
                                            "Simulation Program Coordinator",
                                            "Education Program Coordinator",
                                            "Program Operations Specialist",
                                            "Training Operations Coordinator")
                                    : List.of(
                                            "Program Coordinator",
                                            "Program Operations Specialist")));
        }
        if (has(work, "vba|excel.*automation|process automation")) {
            matches.add(
                    new Recommendation(
                            "Process Automation",
                            "Spreadsheet Automation",
                            Strength.RELATED,
                            "Your employment describes Excel, VBA, or process automation work.",
                            has(work, "vba")
                                    ? List.of(
                                            "Process Automation Specialist", "Excel VBA Developer")
                                    : List.of("Process Automation Specialist")));
        }
        if (has(work, "technical monitoring|application maintenance|maintain.*application|mern")) {
            matches.add(
                    new Recommendation(
                            "Technical Operations",
                            "Application Support",
                            Strength.RELATED,
                            "Application maintenance or technical monitoring can transfer to support roles.",
                            List.of(
                                    "Technical Operations Specialist",
                                    "Application Support Specialist",
                                    "Technical Support Analyst",
                                    "Technical Implementation Specialist")));
        }
        if ((softwareWork || webProjects)
                && has(technical + " " + skills, "pytest|playwright|jest|vitest")) {
            matches.add(
                    new Recommendation(
                            "Software Quality Assurance",
                            "Test Automation",
                            Strength.POSSIBLE,
                            "Your résumé lists testing tools. Check each posting for the depth of testing experience it requires.",
                            List.of("Software QA Analyst", "Junior Test Automation Engineer")));
        }
        if (has(work, "data engineer|data pipelines|data warehousing")) {
            matches.add(
                    new Recommendation(
                            DATA,
                            "Data Pipelines",
                            Strength.STRONG,
                            "Your employment describes data engineering or pipeline work.",
                            List.of("Data Engineer")));
        }

        matches.sort(Comparator.comparing(Recommendation::strength));
        var reviewable =
                matches.stream().filter(match -> match.strength() != Strength.POSSIBLE).toList();
        var families = reviewable.stream().map(Recommendation::family).distinct().toList();
        return new Suggestion(
                new Profile(
                        families.isEmpty() ? "" : families.getFirst(),
                        families.stream().skip(1).toList(),
                        reviewable.stream().map(Recommendation::specialty).distinct().toList(),
                        reviewable.stream()
                                .flatMap(match -> match.titles().stream())
                                .distinct()
                                .toList()),
                evidence,
                List.copyOf(matches));
    }

    public static boolean compatibleSeniority(String preference, String title) {
        String target = seniority(preference);
        String role = seniority(title);
        return target.isEmpty() || role.isEmpty() || target.equals(role);
    }

    private static String seniority(String text) {
        String normalized = normalize(text);
        if (has(normalized, "intern|internship|junior|entry level")) {
            return "entry";
        }
        if (has(normalized, "mid|midlevel")) {
            return "mid";
        }
        if (has(normalized, "senior|sr")) {
            return "senior";
        }
        if (has(normalized, "staff|principal|lead")) {
            return "advanced";
        }
        return "";
    }

    public static int score(Profile profile, String title, String description) {
        String family = normalize(family(title, description));
        String role = normalize(title);
        if (profile.titles().stream().map(ResumeRouting::normalize).anyMatch(role::equals)) {
            return 5;
        }
        if (family.isEmpty()) {
            return 0;
        }
        int score =
                normalize(profile.primaryFamily()).equals(family)
                        ? 2
                        : profile.additionalFamilies().stream()
                                        .map(ResumeRouting::normalize)
                                        .anyMatch(family::equals)
                                ? 1
                                : 0;
        if (score > 0
                && profile.specialties().stream()
                        .map(ResumeRouting::normalize)
                        .map(value -> value.replaceFirst(" development$", ""))
                        .filter(value -> !value.isEmpty())
                        .anyMatch(role::contains)) {
            score += 2;
        }
        return score;
    }
}

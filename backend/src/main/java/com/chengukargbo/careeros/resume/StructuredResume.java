package com.chengukargbo.careeros.resume;

import java.util.List;

public record StructuredResume(
        Contact contact,
        String summary,
        List<Skill> skills,
        List<Employment> employment,
        List<Education> education,
        List<Project> projects,
        List<Certification> certifications) {
    public StructuredResume {
        skills = List.copyOf(skills);
        employment = List.copyOf(employment);
        education = List.copyOf(education);
        projects = List.copyOf(projects);
        certifications = List.copyOf(certifications);
    }

    public record Provenance(int startLine, int endLine, String sourceSection) {}

    public record Contact(
            String name,
            String email,
            String phone,
            String location,
            List<String> urls,
            Provenance provenance) {}

    public record Skill(String name, String category, Provenance provenance) {}

    public record Employment(
            String employer,
            String title,
            String location,
            String startDate,
            String endDate,
            boolean current,
            List<String> responsibilities,
            List<String> achievements,
            List<String> technologies,
            Provenance provenance) {}

    public record Education(
            String institution,
            String credential,
            String field,
            String location,
            String startDate,
            String endDate,
            Provenance provenance) {}

    public record Project(
            String name,
            String description,
            String startDate,
            String endDate,
            List<String> technologies,
            List<String> urls,
            Provenance provenance) {}

    public record Certification(String name, String issuer, String date, Provenance provenance) {}
}

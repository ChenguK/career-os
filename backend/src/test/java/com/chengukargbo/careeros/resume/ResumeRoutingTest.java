package com.chengukargbo.careeros.resume;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ResumeRoutingTest {
    @Test
    void equivalentsMatchWithoutConflatingDifferentEngineeringFamilies() {
        var profile = new ResumeRouting.Profile(ResumeRouting.SOFTWARE, List.of(),
            List.of("Full-Stack Development"), List.of());
        assertThat(ResumeRouting.score(profile, "SWE", "")).isPositive();
        assertThat(ResumeRouting.score(profile, "Software Developer", "")).isPositive();
        assertThat(ResumeRouting.score(profile, "Fullstack Engineer", "")).isGreaterThan(2);
        assertThat(ResumeRouting.score(profile, "Data Engineer", "")).isZero();
    }

    @Test
    void projectEvidenceIsPresentedAsProjectExperience() {
        var resume = new StructuredResume(null, null, List.of(), List.of(), List.of(),
            List.of(new StructuredResume.Project("Web portal", "Web application", null, null,
                List.of("React"), List.of(), null)), List.of());
        var suggestion = ResumeRouting.suggest(resume);
        assertThat(suggestion.profile().primaryFamily()).isEqualTo(ResumeRouting.SOFTWARE);
        assertThat(suggestion.evidence()).containsExactly("Project: Web portal");
    }
    @Test
    void mixedResumeRecommendsOccupationsWithDifferentEvidenceStrengths() {
        var software = new StructuredResume.Employment("Sample Shop", "Software Engineer", null, null,
            null, false, List.of("Maintained an existing MERN application and updated user interfaces"),
            List.of(), List.of("React"), null);
        var operations = new StructuredResume.Employment("Sample College", "Simulation Administrative Assistant",
            null, null, null, false, List.of("Program scheduling and Excel/VBA process automation"), List.of(), List.of(), null);
        var project = new StructuredResume.Project("Named project", "Full-stack web application",
            null, null, List.of("React", "FastAPI", "PostgreSQL"), List.of(), null);
        var skill = new StructuredResume.Skill("Playwright", null, null);
        var resume = new StructuredResume(null, null, List.of(skill), List.of(software, operations),
            List.of(), List.of(project), List.of());
        var result = ResumeRouting.suggest(resume);
        assertThat(result.profile().titles()).contains("Full-Stack Developer", "Simulation Program Coordinator",
            "Excel VBA Developer").doesNotContain("Named project", "Software QA Analyst");
        assertThat(result.evidence()).contains("Project: Named project");
        assertThat(result.recommendations()).anyMatch(match -> match.strength() == ResumeRouting.Strength.POSSIBLE
            && match.titles().contains("Software QA Analyst"));

        var operationsOnly = ResumeRouting.suggest(new StructuredResume(null, null, List.of(),
            List.of(operations), List.of(), List.of(), List.of()));
        assertThat(operationsOnly.profile().titles()).contains("Program Coordinator")
            .doesNotContain("Software Engineer");
    }
}

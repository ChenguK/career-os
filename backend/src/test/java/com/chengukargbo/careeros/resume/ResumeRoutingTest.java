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
}

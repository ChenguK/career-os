package com.chengukargbo.careeros.resume;
import static org.assertj.core.api.Assertions.*;import org.junit.jupiter.api.Test;
class StructuredResumeParserTest {private final StructuredResumeParser parser=new StructuredResumeParser();
 @Test void preservesRelationshipsAcrossMultipleJobsAndSectionsWithoutInventingMissingFacts(){String fixture="""
 Ada Example
 ada@example.test | https://example.test
 SKILLS
 Java, Spring, React
 EXPERIENCE
 Example Corp | Software Engineer | New York, NY | Jan 2023 - Present
 - Built a supported full-stack application.
 - Used Java and React.
 Prior LLC | Administrative Assistant | Boston, MA | 2020 - 2022
 - Coordinated simulation schedules.
 EDUCATION
 Example University | Bachelor of Science | Computer Science
 PROJECTS
 CareerOS | Application tracking platform
 CERTIFICATIONS
 Cloud Fundamentals
 """;var value=parser.parse(fixture);assertThat(value.employment()).hasSize(2);assertThat(value.employment().get(0)).satisfies(j->{assertThat(j.employer()).isEqualTo("Example Corp");assertThat(j.title()).isEqualTo("Software Engineer");assertThat(j.location()).isEqualTo("New York, NY");assertThat(j.startDate()).isEqualTo("Jan 2023");assertThat(j.current()).isTrue();assertThat(j.responsibilities()).containsExactly("Built a supported full-stack application.","Used Java and React.");});assertThat(value.employment().get(1).title()).isEqualTo("Administrative Assistant");assertThat(value.employment().get(1).responsibilities()).containsExactly("Coordinated simulation schedules.");assertThat(value.skills()).extracting(StructuredResume.Skill::name).containsExactly("Java","Spring","React");assertThat(value.education().get(0).institution()).isEqualTo("Example University");assertThat(value.projects().get(0).name()).isEqualTo("CareerOS");assertThat(value.contact().phone()).isNull();assertThat(value.employment()).noneMatch(j->"Manager".equals(j.title()));}
 @Test void keepsMaterialParsesIsolated(){var first=parser.parse("A Person\nEXPERIENCE\nAlpha | Engineer | Remote | 2024 - Present");var second=parser.parse("A Person\nEXPERIENCE\nBeta | Analyst | London | 2020 - 2021");assertThat(first.employment()).extracting(StructuredResume.Employment::employer).containsExactly("Alpha");assertThat(second.employment()).extracting(StructuredResume.Employment::employer).containsExactly("Beta");}
}

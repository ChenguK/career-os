package com.chengukargbo.careeros.humanreview;
import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.resume.StructuredResume;
class ApplicantEvidenceRetrieverTest {
 @Test void frameworkAndPythonQuestionsExcludeUnrelatedEmploymentAndDoNotInferDuration(){
  var provenance=new StructuredResume.Provenance(1,2,"PROJECTS");
  var resume=new StructuredResume(null,null,List.of(new StructuredResume.Skill("React","framework",provenance)),List.of(new StructuredResume.Employment("Clinic","Standardized Patient",null,null,null,false,List.of("Assisted clinical examinations"),List.of(),List.of(),provenance)),List.of(),List.of(new StructuredResume.Project("UI app","Reusable components",null,null,List.of("React","TypeScript"),List.of(),provenance),new StructuredResume.Project("API app","Backend development",null,null,List.of("Python","FastAPI"),List.of(),provenance)),List.of());
  var retriever=new ApplicantEvidenceRetriever();assertThat(retriever.retrieve("What frontend frameworks do you have the most experience with?",resume)).extracting(ApplicantEvidenceRetriever.Match::title).contains("React","UI app").doesNotContain("Standardized Patient at Clinic","API app");
  assertThat(retriever.retrieve("How many years of Python experience?",resume)).isEmpty();
  assertThat(retriever.retrieve("Describe your Python experience",resume)).extracting(ApplicantEvidenceRetriever.Match::title).containsExactly("API app");
  assertThat(retriever.retrieve("Phone number",resume)).isEmpty();
 }
 @Test void writingRanksDirectCloudEvidenceBeforeTransferableProjectsAndExcludesAdministration(){
  var source=new StructuredResume.Provenance(1,2,"Verified resume");var projects=new ArrayList<StructuredResume.Project>();
  for(int i=0;i<7;i++)projects.add(new StructuredResume.Project("React project "+i,"React Node backend API development",null,null,List.of("React","Node","API"),List.of(),source));
  projects.add(new StructuredResume.Project("Cloud project","AWS deployment",null,null,List.of("AWS"),List.of(),source));
  var resume=new StructuredResume(null,null,List.of(),List.of(new StructuredResume.Employment("Clinic","Administrator",null,null,null,false,List.of("Scheduling appointments"),List.of(),List.of(),source)),List.of(),projects,List.of());
  var matches=new ApplicantEvidenceRetriever().retrieveForWriting("Please indicate approximately how many years of professional experience — Azure/AWS","React Node backend API deployment",resume);
  assertThat(matches).hasSize(3);assertThat(matches.getFirst().title()).isEqualTo("Cloud project");assertThat(matches).noneMatch(m->m.title().contains("Administrator"));
 }
 @Test void employerKeywordsCanSelectAdjacentWorkButCannotChangeWhatTheSourceEstablishes(){
  var source=new StructuredResume.Provenance(1,3,"PROJECTS");var project=new StructuredResume.Project("Video search","Built and deployed a web application with API-driven search.",null,null,List.of("React"),List.of(),source);var resume=new StructuredResume(null,null,List.of(),List.of(),List.of(),List.of(project),List.of());
  var matches=new ApplicantEvidenceRetriever().retrieveForWriting("How many years of professional cloud platform experience?","The job requires cloud infrastructure, Azure deployment and React APIs.",resume);
  assertThat(matches).singleElement().satisfies(m->{assertThat(m.title()).isEqualTo("Video search");assertThat(m.provenance()).isEqualTo(source);});assertThat(resume.projects()).containsExactly(project);assertThat(project.description()).contains("deployed a web application").doesNotContain("Azure","cloud","professional");assertThat(project.technologies()).containsExactly("React");
 }

}

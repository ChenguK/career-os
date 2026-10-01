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
  assertThat(retriever.retrieve("How many years of Python experience?",resume)).extracting(ApplicantEvidenceRetriever.Match::title).containsExactly("API app");
  assertThat(retriever.retrieve("Phone number",resume)).isEmpty();
 }
}

package com.chengukargbo.careeros.intelligence;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class WritingCitationRolesTest {
 final ObjectMapper json=new ObjectMapper();
 final WritingIntelligenceService service=new WritingIntelligenceService(List.of(),"NONE",null,null,null,new WritingEvidenceVerifier(),null,json);
 record Saved(Request request,Result revision,Result critic) {}
 Saved saved(){try(var in=getClass().getResourceAsStream("/writing/dev-altus-citation-roles.json")){return json.readValue(in,Saved.class);}catch(Exception e){throw new AssertionError(e);}}
 Result assessed(Result r,List<String> ids){return new Result(r.text(),r.strategy(),r.selectedEvidenceIds(),r.claims(),r.criticFindings(),r.revisionRecommended(),null,new QualityReview(true,true,"",true,"INCLUDED",ids));}
 @Test void actualSavedRevisionPassesRoleCheckButDoesNotBecomeApproved(){var s=saved();assertThat(s.critic().quality().grounded()).isTrue();assertThat(service.qualityPassed(s.request(),s.critic())).isTrue();assertThat(new WritingEvidenceVerifier().reviewed(s.request(),s.revision(),s.critic()).passed()).isTrue();}
 @Test void requiredCitationCannotSatisfySupportingContext(){var s=saved();assertThat(service.qualityPassed(s.request(),assessed(s.critic(),List.of("CLARIFIED:DURATION")))).isFalse();}
 @Test void unknownOrUnselectedSourceIsRejected(){var s=saved();for(String id:List.of("INVENTED","RESUME:1139:SKILL:RESTful API Design"))assertThat(service.qualityPassed(s.request(),assessed(s.critic(),List.of("CLARIFIED:DURATION",id)))).isFalse();}
 @Test void repeatedAuthorizedIdsAreHarmless(){var s=saved();var id=FactFirstAnswer.prepare(s.request()).supporting().getFirst().evidenceId();assertThat(service.qualityPassed(s.request(),assessed(s.critic(),List.of(id,id,"CLARIFIED:DURATION")))).isTrue();}
 @Test void criticApprovalCannotOverrideChangedProtectedDuration(){var s=saved();String bad=s.critic().text().replace("0 years","3 years");var r=new Result(bad,"bad",s.critic().selectedEvidenceIds(),s.critic().claims(),List.of(),false,null,s.critic().quality());assertThat(service.qualityPassed(s.request(),r)).isFalse();assertThat(new WritingEvidenceVerifier().reviewed(s.request(),r,r).passed()).isFalse();}
 @Test void factualAndDirectStylesHaveNoArtificialSupportingRequirement(){var s=saved();for(String style:List.of("FACTUAL","DIRECT")){var request=new Request(Capability.ANSWER_WRITER,s.request().question(),"TEXT",s.request().evidence(),List.of(),ApplicantWritingContext.VERSION+" STYLE_REVIEW_V1 Answer style: "+style+". "+AnswerStyle.valueOf(style).instruction,null,List.of());var fact=FactFirstAnswer.prepare(FactFirstAnswer.enroll(request));assertThat(fact.route()).isEqualTo(FactFirstAnswer.Route.FACTUAL);}}
 @Test void approvalCannotPromoteProjectEvidenceToPlatformEmployment(){var s=saved();var project=FactFirstAnswer.prepare(s.request()).supporting().getFirst();String span="I have professional employment experience deploying AWS Lambda.";String text=FactFirstAnswer.prepare(s.request()).factualAnswer()+" "+span;var claims=List.of(new Claim(FactFirstAnswer.prepare(s.request()).factualAnswer(),"CLARIFIED:DURATION",FactFirstAnswer.prepare(s.request()).factualAnswer()),new Claim(span,project.evidenceId(),project.quote()));var approved=new Result(text,"unsafe critic approval",List.of(project.evidenceId()),claims,List.of(),false,null,new QualityReview(true,true,"",true,"INCLUDED",List.of(project.evidenceId())));var result=new WritingEvidenceVerifier().reviewed(s.request(),approved,approved);assertThat(result.passed()).isFalse();assertThat(result.findings()).anyMatch(v->v.contains("Named platform/service")).anyMatch(v->v.contains("professional employment"));}

 @Test void evenUnusedSelectedIdsMustBelongToTheAuthorizedBrief(){var s=saved();var c=s.critic();var invalid=new Result(c.text(),c.strategy(),List.of("RESUME:1139:SKILL:RESTful API Design"),c.claims(),List.of(),false,null,c.quality());assertThat(new WritingEvidenceVerifier().reviewed(s.request(),s.revision(),invalid).passed()).isFalse();}

 @Test void compoundLabelsKeepDistinctCanonicalTechnologies(){
  var catalog=com.chengukargbo.careeros.evidence.SkillRelationshipCatalog.DEFAULT;
  assertThat(catalog.recognize("AWS/Azure")).containsExactlyInAnyOrder("aws","azure");
  assertThat(catalog.recognize("React/Vue")).containsExactlyInAnyOrder("react","vue");
  assertThat(catalog.recognize("JavaScript/TypeScript")).containsExactlyInAnyOrder("javascript","typescript");
  assertThat(catalog.recognize("MySQL/PostgreSQL")).containsExactlyInAnyOrder("mysql","postgresql");
  assertThat(catalog.recognize("Docker/Kubernetes")).containsExactlyInAnyOrder("docker","kubernetes");
  assertThat(catalog.recognize("Python/Django/FastAPI")).containsExactlyInAnyOrder("python","django","fastapi");
  assertThat(catalog.recognize("Amazon Web Services experience")).containsExactly("aws");
 }

 @Test void restoresOnlyTheExactZeroDurationOpening(){
  var fixture=saved();
  var verifier=new WritingEvidenceVerifier();
  String canonical=fixture.revision().text();
  String variant=canonical.replace("Azure/AWS","Azure or AWS");
  assertThat(verifier.employerLabelCorrection(fixture.request(),variant)).hasValueSatisfying(correction->
      assertThat(correction.text()).isEqualTo(canonical));
  assertThat(verifier.employerLabelCorrection(fixture.request(),variant.replace("0 years","2 years"))).isEmpty();
  assertThat(verifier.employerLabelCorrection(fixture.request(),variant.replace("Azure or AWS","AWS"))).isEmpty();
  var request=fixture.request();
  var separate=new Request(request.capability(),"Report each duration separately. "+request.question(),request.controlType(),
      request.evidence(),request.styleReferences(),request.preferences(),request.priorDraft(),request.revisionInstructions(),request.prepared());
  assertThat(verifier.employerLabelCorrection(separate,variant)).isEmpty();
 }

}

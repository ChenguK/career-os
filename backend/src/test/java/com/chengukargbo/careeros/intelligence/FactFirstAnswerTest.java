package com.chengukargbo.careeros.intelligence;
import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;
class FactFirstAnswerTest {
 static Request request(AnswerStyle style){return FactFirstAnswer.enroll(WritingIntelligenceService.answerRequest("How many years of professional experience with Azure/AWS?","TEXT",List.of(
  new Evidence("q","EMPLOYER_QUESTION","Question",null,new AnswerField("text","Brief response",null,900,null,null,"AI_POLICY_UNKNOWN")),
  new Evidence("CLARIFIED:DURATION","APPLICANT_PROFESSIONAL_DURATION","0 years of professional experience with Azure/AWS."),
  new Evidence("project","APPLICANT_PROJECT","API Project: Built RESTful APIs with Node.js and Express. Technologies: Node.js, Express.",new EvidenceSource("API Project","PERSONAL_PROJECT",List.of("Node.js","Express"),"RESUME:fixture","a".repeat(64),"Personal Projects",1,3)),
  new Evidence("role","AUTHORITATIVE_JOB_CONTEXT","REPEATED_EMPLOYER_TEXT ".repeat(200))),ApplicantWritingContext.VERSION+style.instructions()));}
 @Test void briefContainsRequiredFactsClassifiedSourceQuotesAndNoRoleAsApplicantFact(){var b=FactFirstAnswer.prepare(request(AnswerStyle.PROFESSIONAL));assertThat(b.route()).isEqualTo(FactFirstAnswer.Route.EDITORIAL);assertThat(b.factualAnswer()).isEqualTo("0 years of professional experience with Azure/AWS.");assertThat(b.supporting().getFirst().provenance().classification()).isEqualTo("PERSONAL_PROJECT");assertThat(b.supporting().getFirst().quote()).isEqualTo("Built RESTful APIs with Node.js and Express.");assertThat(b.prohibitedInferences()).anyMatch(v->v.contains("paid employment"));}
 @Test void factualStyleIsDeterministic(){var b=FactFirstAnswer.prepare(request(AnswerStyle.FACTUAL));assertThat(b.route()).isEqualTo(FactFirstAnswer.Route.FACTUAL);assertThat(FactFirstAnswer.check(b,b.factualAnswer()).passed()).isTrue();}
 @Test void locallyVerifiedNaturalCompositionAccountsForTheEntireCandidate(){var b=FactFirstAnswer.prepare(request(AnswerStyle.PROFESSIONAL));assertThat(FactFirstAnswer.check(b,"I have "+b.factualAnswer()+" In a personal project, I built RESTful APIs with Node.js and Express.").passed()).isTrue();}
 @ParameterizedTest @ValueSource(strings={"I have 5 years of professional experience with Azure/AWS.","I have 0 years of professional experience with Azure/AWS. I managed cloud infrastructure.","I have 0 years of professional experience with Azure/AWS. That project prepares me for cloud operations.","I have 0 years of professional experience with Azure/AWS. I built RESTful APIs with Node.js and Express professionally.","I have 0 years of professional experience with Azure/AWS. In a personal project, I built RESTful APIs with Node.js and Express. This means I can manage AWS.","I do not have 0 years of professional experience with Azure/AWS."})
 void changedOrUnaccountedRelationshipsNeverPassLocalVerification(String text){assertThat(FactFirstAnswer.check(FactFirstAnswer.prepare(request(AnswerStyle.PROFESSIONAL)),text).passed()).isFalse();}
 @Test void protectedNumberFailureIsHardNotARequestForAnUnnecessaryCritic(){var b=FactFirstAnswer.prepare(request(AnswerStyle.PROFESSIONAL));assertThat(FactFirstAnswer.check(b,"3 years of professional experience with Azure/AWS.").hardFailure()).isTrue();}
 @Test void aValidCitationOrSharedNounsDoNotProveAParaphrase(){var b=FactFirstAnswer.prepare(request(AnswerStyle.PROFESSIONAL));assertThat(FactFirstAnswer.check(b,"I have "+b.factualAnswer()+" My project involved API development.").reason()).startsWith("SEMANTIC_REVIEW_REQUIRED");}
 @Test void narrativeReceivesSemanticReviewEvenForClosedClauses(){var b=FactFirstAnswer.prepare(request(AnswerStyle.NARRATIVE));assertThat(FactFirstAnswer.check(b,b.factualAnswer()+" "+b.supporting().getFirst().realizations().getFirst()).reason()).startsWith("NARRATIVE_SEMANTICS");}
 @Test void missingDurationIsNotInferredAsZeroFromProjects(){var r=request(AnswerStyle.PROFESSIONAL);r=new Request(r.capability(),r.question(),r.controlType(),r.evidence().stream().filter(e->!e.id().equals("CLARIFIED:DURATION")).toList(),r.styleReferences(),r.preferences(),null,List.of());assertThat(FactFirstAnswer.prepare(r).route()).isEqualTo(FactFirstAnswer.Route.NEEDS_INFORMATION);}
 @Test void editorProjectionIsCompactAndHasNoFullResumeOrEmployerDescription(){var json=new ObjectMapper();var r=request(AnswerStyle.PROFESSIONAL);var p=new GroqWritingIntelligenceProvider("fixture","fixture",json,wire->{throw new AssertionError("No network");});String body=json.writeValueAsString(p.outboundBody(r));assertThat(body).contains("answerBrief","PERSONAL_PROJECT","Preserve","Node.js").doesNotContain("REPEATED_EMPLOYER_TEXT","writingContext");var old=new Request(r.capability(),r.question(),r.controlType(),r.evidence(),r.styleReferences(),FactFirstAnswer.scope(r.preferences()),null,List.of());assertThat(((Number)p.requestMetadata(r).get("bodyBytes")).longValue()).isLessThan(((Number)p.requestMetadata(old).get("bodyBytes")).longValue());}
 @Test void closedClauseProofRequiresBothFieldLengthAndEveryRequiredComponent(){var r=request(AnswerStyle.FACTUAL);var b=FactFirstAnswer.prepare(r);assertThat(FactFirstAnswer.check(b,"x".repeat(901)).reason()).isEqualTo("FIELD_LENGTH");assertThat(FactFirstAnswer.check(b,"0").passed()).isFalse();}
 @Test void markerIsVersionedAndLegacyScopeIsUnchanged(){var r=request(AnswerStyle.PROFESSIONAL);assertThat(FactFirstAnswer.applies(r)).isTrue();assertThat(FactFirstAnswer.scope(r.preferences())).doesNotContain(FactFirstAnswer.VERSION);}
 @Test void conflictingRequiredFactsAreNotCombinedIntoAConfidentAnswer(){var r=request(AnswerStyle.FACTUAL);var evidence=new ArrayList<>(r.evidence());evidence.add(new Evidence("CLARIFIED:DURATION","APPLICANT_PROFESSIONAL_DURATION","5 years of professional experience with Azure/AWS."));var conflict=new Request(r.capability(),r.question(),r.controlType(),evidence,r.styleReferences(),r.preferences(),null,List.of());var brief=FactFirstAnswer.prepare(conflict);assertThat(brief.route()).isEqualTo(FactFirstAnswer.Route.NEEDS_INFORMATION);assertThat(FactFirstAnswer.check(brief,"0 years of professional experience with Azure/AWS. 5 years of professional experience with Azure/AWS.").passed()).isFalse();}

 @Test void zeroDurationEquivalencePreservesExactProfessionalScope(){
  var packet=FactFirstAnswer.enroll(WritingIntelligenceService.answerRequest(
      "Years of professional experience — CI/CD","TEXT",
      List.of(new Evidence("CLARIFIED:DURATION","APPLICANT_PROFESSIONAL_DURATION","0 years of professional experience with CI/CD.")),
      ApplicantWritingContext.VERSION+AnswerStyle.PROFESSIONAL.instructions()));
  var brief=FactFirstAnswer.prepare(packet);
  for(String equivalent:List.of("I have no professional experience with CI/CD tools.","No professional experience with CI/CD.",
      "I do not have professional experience with CI/CD.","Zero years of professional CI/CD experience.")){
   assertThat(FactFirstAnswer.check(brief,equivalent).passed()).as(equivalent).isTrue();
   assertThat(FactFirstAnswer.equivalentZeroDurationAnswer(brief,brief.factualAnswer(),equivalent)).isTrue();
  }
  for(String different:List.of("I have never used CI/CD.","No CI/CD experience.","I have no experience with CI/CD.",
      "I have two years of professional CI/CD experience.","I have no professional software development experience."))
   assertThat(FactFirstAnswer.check(brief,different).hardFailure()).as(different).isTrue();
 }
 @Test void punctuationPreservesTheDurationButDoesNotVerifyTheRest(){
  var packet=FactFirstAnswer.enroll(WritingIntelligenceService.answerRequest(
      "Years of professional experience — CI/CD","TEXT",
      List.of(new Evidence("CLARIFIED:DURATION","APPLICANT_PROFESSIONAL_DURATION","0 years of professional experience with CI/CD.")),
      ApplicantWritingContext.VERSION+AnswerStyle.PROFESSIONAL.instructions()));
  var brief=FactFirstAnswer.prepare(packet);
  for(String ending:List.of(", though I have worked with CI/CD in personal projects.",
      ", though I have worked with CI/CD pipelines in personal projects.",", but I implemented a pipeline.")){
   var text="I have 0 years of professional experience with CI/CD"+ending;
   assertThat(FactFirstAnswer.check(brief,text).reason()).startsWith("SEMANTIC_REVIEW_REQUIRED");
   var result=new Result(text,"fixture",List.of("CLARIFIED:DURATION"),
       List.of(new Claim("0 years of professional experience with CI/CD","CLARIFIED:DURATION",
           "0 years of professional experience with CI/CD.")),List.of(),false);
   assertThat(new WritingEvidenceVerifier().verify(packet,result).findings())
       .doesNotContain("Professional duration requires separately explicit evidence");
  }
  for(String opening:List.of("I have 1 year of professional experience with CI/CD","I have 0 years of professional experience with CI/CD tools",
      "I have 0 years of personal experience with CI/CD","I do not have 0 years of professional experience with CI/CD"))
   assertThat(FactFirstAnswer.check(brief,opening+", though I used it in personal projects.").hardFailure()).isTrue();
 }
 @Test void registeredSpellingPreservesScopeAndProfessionalCompleteness(){
  for(String subject:List.of("Microservices","Docker","Node.js","CI/CD","JavaScript","PostgreSQL")){
   var request=FactFirstAnswer.enroll(WritingIntelligenceService.answerRequest(
       "Years of professional experience — "+subject,"TEXT",
       List.of(new Evidence("CLARIFIED:DURATION","APPLICANT_PROFESSIONAL_DURATION","0 years of professional experience with "+subject+".")),
       ApplicantWritingContext.VERSION+AnswerStyle.PROFESSIONAL.instructions()));
   var brief=FactFirstAnswer.prepare(request);
   String lower="I have 0 years of professional experience with "+subject.toLowerCase(Locale.ROOT)+".";
   assertThat(FactFirstAnswer.check(brief,lower).passed()).as(subject).isTrue();
   assertThat(FactFirstAnswer.check(brief,lower.replace("0 years","2 years")).hardFailure()).isTrue();
   assertThat(FactFirstAnswer.check(brief,lower.replace("professional","personal")).hardFailure()).isTrue();
   assertThat(FactFirstAnswer.check(brief,lower.replace("with ","with other ")).hardFailure()).isTrue();
   assertThat(FactFirstAnswer.check(brief,lower+" I built production systems.").passed()).isFalse();
  }
 }
 @Test void spellingDoesNotExpandUnknownOrCompoundSubjects(){
  for(var pair:List.of(List.of("Java","JavaScript"),List.of("React","React Native"),List.of("AWS","Azure"),
      List.of("PostgreSQL","MySQL"),List.of("C","C++"),List.of("C","C#"),List.of("Azure/AWS","AWS"),
      List.of("ZetaTech","zetatech"))){
   String subject=pair.getFirst();
   var packet=FactFirstAnswer.enroll(WritingIntelligenceService.answerRequest(
       "Years of professional experience — "+subject,"TEXT",
       List.of(new Evidence("CLARIFIED:DURATION","APPLICANT_PROFESSIONAL_DURATION","0 years of professional experience with "+subject+".")),
       ApplicantWritingContext.VERSION+AnswerStyle.PROFESSIONAL.instructions()));
   var brief=FactFirstAnswer.prepare(packet);
   assertThat(FactFirstAnswer.check(brief,brief.factualAnswer()).passed()).isTrue();
   assertThat(FactFirstAnswer.check(brief,"0 years of professional experience with "+pair.getLast()+".").hardFailure())
       .as(pair.toString()).isTrue();
  }
 }
 @Test void editorGetsFactualDraftAndCriticGetsOnlyAnswerReviewInstructions(){
  var editor=request(AnswerStyle.PROFESSIONAL);
  var json=new ObjectMapper();
  var wire=json.valueToTree(ApplicantWritingContext.wirePacket(editor,json));
  assertThat(wire.path("factualDraftComplete").asBoolean()).isTrue();
  assertThat(wire.path("factualDraft").asText()).contains("0 years","RESTful APIs");
  var critic=new Request(Capability.WRITING_CRITIC,editor.question(),editor.controlType(),
      editor.evidence(),editor.styleReferences(),editor.preferences(),"Candidate",
      List.of(ApplicantWritingContext.RELATIONSHIP_REVIEW),editor.prepared());
  var review=json.valueToTree(ApplicantWritingContext.wirePacket(critic,json));
  assertThat(review.path("candidateToVerify").asText()).isEqualTo("Candidate");
  assertThat(review.path("feedback").size()).isZero();
  assertThat(FactFirstAnswer.reviewInstructions(critic)).contains("return it verbatim")
      .doesNotContain("SEMANTIC_WRITING_IMPROVEMENTS","canonicalApplicantEvidence");
 }
 @Test void microservicesDraftPreservesRelatedScopeAndExplicitlyMarksIncompleteFragments(){
  String duration="0 years of professional experience with Microservices.";
  String testimony="In my personal projects, I developed RESTful APIs and organized modular backend components related to microservices. Independent deployment is unconfirmed.";
  var source=new EvidenceSource("Microservices architecture","APPLICANT_CONFIRMED_UNSPECIFIED_EXPERIENCE",
      List.of(),"KNOWLEDGE:fixture",null,"APPLICANT_TESTIMONY",null,null);
  var field=new Evidence("q","EMPLOYER_QUESTION","Question",null,new AnswerField("text",null,null,900,null,null,null));
  for(String quote:List.of(testimony,"Related to microservices: RESTful APIs and modular backend components")){
   var request=FactFirstAnswer.enroll(WritingIntelligenceService.answerRequest(
       "Years of professional experience — Microservices","TEXT",List.of(field,
           new Evidence("CLARIFIED:DURATION","APPLICANT_PROFESSIONAL_DURATION",duration),
           new Evidence("KNOWLEDGE:fixture","APPLICANT_CONFIRMED_CONTEXT",quote,source)),
       ApplicantWritingContext.VERSION+AnswerStyle.PROFESSIONAL.instructions()));
   var input=request.prepared().draftInput();
   assertThat(input.complete()).isEqualTo(quote.equals(testimony));
   assertThat(input.text()).isEqualTo(quote.equals(testimony)?duration+" "+testimony:duration);
  }
 }
}

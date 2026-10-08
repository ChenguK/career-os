package com.chengukargbo.careeros.intelligence;

import static org.assertj.core.api.Assertions.*;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.writing.SemanticWritingReviewService.Proposal;

class CompositeWritingEvidenceValidatorTest {
 private final ObjectMapper json=new ObjectMapper();
 private final CompositeWritingEvidenceValidator validator=new CompositeWritingEvidenceValidator(json);
 @Test void entityActionsStayIndependentAcrossSentencesAndConjunctions(){
  var a=new Evidence("A","APPLICANT_EMPLOYMENT","{\"employer\":\"Company A\",\"responsibilities\":[\"Maintained an existing website\",\"Maintained an existing application\",\"Improved the checkout flow\"]}");
  var b=new Evidence("B","APPLICANT_PROJECT","{\"name\":\"Project B\",\"description\":\"Designed a modular full-stack system. Developed structured data models\",\"technologies\":[\"React\",\"Python\"]}");
  var sources=List.of(a,b);
  for(String text:List.of("I maintained Company A's existing website. I developed Project B.","I maintained Company A's website and developed Project B.","At Company A, I maintained an existing application. I also developed Project B using React and Python.")){
   var claims=validator.attributedClaims(text,sources);assertThat(claims).hasSize(2);assertThat(claims.getFirst().entity()).isEqualTo("A");assertThat(claims.getLast().entity()).isEqualTo("B");assertThat(claims).allSatisfy(c->{assertThat(c.support().status()).isEqualTo(CurrentClaimValidator.Status.SUPPORTED);assertThat(text.substring(c.start(),c.end())).isEqualTo(c.text());});
  }
  var pronoun=validator.attributedClaims("I maintained Company A's website. I later improved its checkout flow.",sources);assertThat(pronoun).allSatisfy(c->assertThat(c.support().status()).isEqualTo(CurrentClaimValidator.Status.SUPPORTED));
  for(String extra:List.of("Go","React to triple revenue","React front end"))assertThat(validator.attributedClaims("I developed Project B using "+extra+".",sources).getFirst().support().status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);
  for(String text:List.of("I built Company A's website from scratch.","I maintained Company A's existing website. I also rebuilt Company A's entire platform."))assertThat(validator.attributedClaims(text,sources).getLast().support().status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);
  var other=new Evidence("C",b.kind(),b.text().replace("Project B","Project A"));var ambiguous=validator.attributedClaims("I worked on Project A and Project B. I rebuilt it.",List.of(b,other));assertThat(ambiguous.getLast().entity()).isNull();assertThat(ambiguous.getLast().support().components()).anyMatch(c->c.kind().equals("ENTITY_BINDING")&&c.explanation().contains("reliably resolve"));
 }
 @Test void currentMixedParagraphKeepsMaintenanceDevelopmentAndPersonalOutcomeSeparate(){
  var p=new Evidence(project.id(),project.kind(),project.text().replace("I built a modular full-stack system","Platform Architecture: Designed a modular full-stack system for professional actors. Search: Developed structured data models and scoring logic"));
  String text="At Khonje Designs Jewelry, I maintained and improved an existing MERN stack e-commerce website, updating the user interface and functionality to create a more streamlined experience. I've also developed The Working Actor OS, a modular full-stack project using React, TypeScript, FastAPI, and PostgreSQL. These experiences have given me practical experience with several technologies relevant to your engineering team, along with an appreciation for building applications around the people who use them.";
  var claims=validator.attributedClaims(text,List.of(employment,p,job));assertThat(claims).hasSize(3);assertThat(claims.getFirst().support().status()).as("%s",claims.getFirst()).isEqualTo(CurrentClaimValidator.Status.SUPPORTED);assertThat(claims.get(1).support().status()).as("%s",claims.get(1)).isEqualTo(CurrentClaimValidator.Status.SUPPORTED);assertThat(claims.getLast().support().status()).isEqualTo(CurrentClaimValidator.Status.UNVERIFIABLE);assertThat(claims.getLast().support().components()).extracting(CompositeWritingEvidenceValidator.Component::kind).containsExactly("EXPERIENCE_RELATIONSHIP","PERSONAL_OUTCOME");
  var identityOnly=new Evidence(p.id(),p.kind(),"{\"name\":\"THE WORKING ACTOR OS\",\"technologies\":[\"React\"]}");assertThat(validator.attributedClaims(claims.get(1).text(),List.of(identityOnly)).getFirst().support().status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);
 }
 private final Evidence employment=new Evidence("RESUME:889:EMPLOYMENT:3","APPLICANT_EMPLOYMENT","""
  {"employer":"Khonje Designs Jewelry","title":"Software Engineer","responsibilities":[
   "Process UI Improvements: Updated and maintained the client's e-commerce site to improve the user experience and meet evolving design specifications",
   "Platform Maintenance: Maintained and enhanced an existing MERN stack e-commerce site, improving functionality and supporting a cleaner, more streamlined shopping experience."]}
  """);
 private final Evidence project=new Evidence("RESUME:889:PROJECT:0","APPLICANT_PROJECT","""
  {"name":"THE WORKING ACTOR OS","description":"I built a modular full-stack system","technologies":["React","TypeScript","FastAPI","PostgreSQL"]}
  """);
 private final Evidence job=new Evidence("JOB:current","AUTHORITATIVE_JOB_CONTEXT","""
  {"company":"Turquoise Health","technologies":["React","TypeScript","Python","PostgreSQL","SQL","Django","Vue.js"]}
  """);
 private final Evidence summary=new Evidence("RESUME:889:SUMMARY","APPLICANT_SUMMARY","Programming skills include Python.");
 private static final String KHONJE="At Khonje Designs Jewelry I updated and maintained the client’s MERN‑stack e‑commerce site, improving functionality and supporting a cleaner, more streamlined shopping experience.";
 private static final String TECH="In the Working Actor OS project I built the front end with React and TypeScript and connected it to a FastAPI back end using PostgreSQL, giving me practical experience with several of the technologies Turquoise Health uses, such as React, TypeScript, Python‑based services, and PostgreSQL.";
 @Test void verifiedProjectContextResolvesTheseTechnologiesButNotAnInferredExperienceChange(){
  var source=new Evidence(project.id(),project.kind(),project.text().replace("I built a modular full-stack system","Platform Architecture: Designed a modular full-stack system for professional actors"));
  String a="In my personal project THE WORKING ACTOR OS I designed a modular full-stack system using React, TypeScript, FastAPI, PostgreSQL.",b="Working with these technologies gave me practical experience that overlaps with several of the technologies Turquoise Health uses, while strengthening my experience building full-stack applications.";
  var current=List.of(source,job,summary);var result=validator.evaluate(proposal(a+" "+b,List.of(source,job)),current);
  assertThat(result.components()).anyMatch(c->c.kind().equals("PROJECT_DESCRIPTION")&&c.status()==CurrentClaimValidator.Status.SUPPORTED);
  assertThat(result.components()).anyMatch(c->c.kind().equals("PROJECT_TECHNOLOGY_EXPERIENCE")&&c.status()==CurrentClaimValidator.Status.SUPPORTED);
  assertThat(result.relationship().status()).isEqualTo(CurrentClaimValidator.Status.SUPPORTED);
  assertThat(result.components().stream().filter(c->c.status()!=CurrentClaimValidator.Status.SUPPORTED)).singleElement().satisfies(c->{assertThat(c.kind()).isEqualTo("EXPERIENCE_CHANGE");assertThat(c.text()).isEqualTo("strengthening my experience building full-stack applications");assertThat(c.explanation()).contains("does not establish","claimed change");});
  assertThat(validator.evaluate(proposal(b,List.of(source,job)),current,a).components()).anyMatch(c->c.kind().equals("EXPERIENCE_CHANGE"));
  String overlap=b.substring(0,b.indexOf(", while"))+".";assertThat(validator.evaluate(proposal(overlap,List.of(source,job)),current,a).status()).isEqualTo(CurrentClaimValidator.Status.SUPPORTED);
 }
 @Test void anaphoraCannotBorrowUnverifiedOrDifferentProjectContext(){
  String b="Working with these technologies gave me practical experience that overlaps with several of the technologies Turquoise Health uses.";
  var current=List.of(project,job,summary);
  for(String unverified:List.of("", "In the Working Actor OS project I independently built a modular full-stack system using React.","Employer requirements include React and TypeScript."))assertThat(validator.evaluate(proposal(b,List.of(project,job)),current,unverified).status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);
  var other=new Evidence("RESUME:9:PROJECT:1",project.kind(),project.text().replace("THE WORKING ACTOR OS","Other Project"));assertThat(validator.evaluate(proposal(b,List.of(project,job)),List.of(project,other,job),"In the Other Project project I built a modular full-stack system using React and TypeScript.").status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);
 }
 private Proposal proposal(String text,List<Evidence> sources){return new Proposal("FIXTURE","original",text,"Reason",sources.stream().map(Evidence::id).toList(),List.of(new Claim(text,sources.getFirst().id(),"imprecise quotation")),"FACTUAL_REPAIR");}
 @Test void formattingNormalizationDoesNotRewriteFacts(){
  assertThat(WritingReferenceNormalization.contains("I maintained the client's e-commerce site.","I MAINTAINED the client’s e‑commerce site,")).isTrue();
  assertThat(WritingReferenceNormalization.normalize("  A\nB  ")).isEqualTo("a b");
  for(String different:List.of("built","created","did not maintain"))assertThat(WritingReferenceNormalization.contains("I maintained a site","I "+different+" a site")).isFalse();
  assertThat(WritingReferenceNormalization.contains("FastAPI exposure","Django professional duration")).isFalse();
 }
 @Test void compositeActionsPropertiesAndOutcomesBindToTwoResponsibilitiesOfOneEntity(){
  var support=validator.evaluate(proposal(KHONJE,List.of(employment)),List.of(employment));
  assertThat(support.status()).isEqualTo(CurrentClaimValidator.Status.SUPPORTED);
  assertThat(support.components()).allMatch(c->c.status()==CurrentClaimValidator.Status.SUPPORTED);
  assertThat(support.components().stream().flatMap(c->c.frameIds().stream())).contains(employment.id()+"/responsibilities/0",employment.id()+"/responsibilities/1");
  assertThat(support.references().getFirst().precision()).isEqualTo("REFERENCE_IMPRECISE");
  assertThat(support.references().getFirst().declaredQuote()).isEqualTo("imprecise quotation");
 }
 @Test void maintenanceCannotBecomeConstruction(){assertThat(validator.evaluate(proposal(KHONJE.replace("updated and maintained","built"),List.of(employment)),List.of(employment)).status()).isEqualTo(CurrentClaimValidator.Status.SUPERSEDED);}
 @Test void differentEmploymentFramesCannotSupplyMissingAction(){
  var a=new Evidence(employment.id(),employment.kind(),employment.text().replace("Updated and maintained","Maintained"));
  var other=new Evidence("RESUME:889:EMPLOYMENT:9",employment.kind(),employment.text().replace("Khonje Designs Jewelry","Other Employer"));
  assertThat(validator.evaluate(proposal(KHONJE,List.of(a)),List.of(a,other)).status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);
 }
 @Test void titlesCannotProveAccomplishments(){var title=new Evidence(employment.id(),employment.kind(),"{\"employer\":\"Khonje Designs Jewelry\",\"title\":\"Built MERN platforms\"}");assertThat(validator.evaluate(proposal(KHONJE,List.of(title)),List.of(title)).status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);}
 @Test void negatedSourceActionsCannotProvePositiveClaims(){var negative=new Evidence(employment.id(),employment.kind(),employment.text().replace("Updated and maintained","Never updated or maintained").replace("Maintained and enhanced","Never maintained or enhanced"));assertThat(validator.evaluate(proposal(KHONJE,List.of(negative)),List.of(negative)).status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);}
 @Test void differentNamedAssetsWithinOneRoleCannotBeComposed(){var role=new Evidence(employment.id(),employment.kind(),"{\"employer\":\"Khonje Designs Jewelry\",\"responsibilities\":[\"Updated the client's red site\",\"Maintained the client's blue MERN site\"]}");assertThat(validator.evaluate(proposal("At Khonje Designs Jewelry I updated and maintained the client’s MERN site.",List.of(role)),List.of(role)).status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);}
 @Test void employerRequirementsOutsideTechnologySummaryKeepTheirOwnRoleAndFrames(){var employer=new Evidence(job.id(),job.kind(),job.text().replace("\"company\":","\"responsibilities\":[\"Develop Django websites\",\"Proficiency in Vue.js\"],\"company\":"));var support=validator.evaluate(proposal(TECH,List.of(project,employer)),List.of(project,employer,summary));assertThat(support.relationship().employerOnly()).contains("Django","Vue.js");assertThat(support.frames()).anyMatch(f->f.role().equals("EMPLOYER")&&f.field().equals("responsibilities")&&f.text().contains("Django"));}
 @Test void sameRoleStillCannotTransferBuiltToolsPredicateToMaintainedPlatform(){
  var role=new Evidence("RESUME:9:EMPLOYMENT:0","APPLICANT_EMPLOYMENT","{\"employer\":\"Office\",\"responsibilities\":[\"Built Excel tools and maintained a MERN platform\"]}");
  assertThat(validator.evaluate(proposal("At Office I built a MERN platform.",List.of(role)),List.of(role)).status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);
 }
 @Test void additionalScopeAndUnprovedOutcomeRemainWithheld(){for(String text:List.of(KHONJE.replace("improving functionality","doubling revenue"),KHONJE.replace("I updated","I independently updated"),KHONJE.replace("functionality","functionality and security")))assertThat(validator.evaluate(proposal(text,List.of(employment)),List.of(employment)).status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);}
 @Test void compatibleProjectDescriptionAndTechnologyFieldsCompose(){assertThat(validator.evaluate(proposal("In the Working Actor OS project I built a modular full-stack system using React and TypeScript.",List.of(project)),List.of(project)).status()).isEqualTo(CurrentClaimValidator.Status.SUPPORTED);}
 @Test void relationshipUsesApplicantEmployerIntersectionButTopologyIsIndependent(){
  var support=validator.evaluate(proposal(TECH,List.of(project,job)),List.of(project,job,summary));
  assertThat(support.status()).isEqualTo(CurrentClaimValidator.Status.PARTIALLY_SUPPORTED);
  assertThat(support.relationship().status()).isEqualTo(CurrentClaimValidator.Status.SUPPORTED);
  assertThat(support.relationship().overlap()).contains("React","TypeScript","Python","PostgreSQL").doesNotContain("Django","Vue.js");
  assertThat(support.relationship().employerOnly()).contains("Django","Vue.js");
  assertThat(support.components()).anyMatch(c->c.kind().equals("IMPLEMENTATION_TOPOLOGY")&&c.status()==CurrentClaimValidator.Status.PARTIALLY_SUPPORTED);
 }
 @Test void employerCannotProveApplicantPythonOrDjango(){
  var withoutPython=validator.evaluate(proposal(TECH,List.of(project,job)),List.of(project,job));
  assertThat(withoutPython.relationship().status()).isEqualTo(CurrentClaimValidator.Status.PARTIALLY_SUPPORTED);
  assertThat(validator.evaluate(proposal(TECH,List.of(job)),List.of(job)).status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);
 }
 @Test void overlapCannotBorrowAnotherEmployersIdentity(){assertThat(validator.evaluate(proposal(TECH.replace("Turquoise Health","Different Employer"),List.of(project,job)),List.of(project,job,summary)).relationship().status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);}
 @Test void exactStackIsNotOverlap(){var support=validator.evaluate(proposal(TECH.replace("several of the technologies","the exact stack"),List.of(project,job)),List.of(project,job,summary));assertThat(support.relationship().status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);}
 @Test void correctedOverlapPassesButJobOnlyFrameworksAndDurationRemainWithheld(){String natural="I have experience with several of the technologies Turquoise Health uses, such as React, TypeScript, Python and PostgreSQL.";var sources=List.of(project,job,summary);assertThat(validator.evaluate(proposal(natural,List.of(project,job)),sources).status()).isEqualTo(CurrentClaimValidator.Status.SUPPORTED);for(String unsupported:List.of(natural.replace("PostgreSQL","Django"),natural.replace("PostgreSQL","Vue"),natural.replace("PostgreSQL","Vue.js"),natural.replace("PostgreSQL","SQL"),natural.replace("experience","five years of professional experience")))assertThat(validator.evaluate(proposal(unsupported,List.of(project,job)),sources).status()).isNotEqualTo(CurrentClaimValidator.Status.SUPPORTED);}
}

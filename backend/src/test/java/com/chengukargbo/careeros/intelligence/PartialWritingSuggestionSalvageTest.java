package com.chengukargbo.careeros.intelligence;
import static org.assertj.core.api.Assertions.*;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;
import java.util.*;import org.junit.jupiter.api.Test;import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.writing.SemanticWritingReviewService.Proposal;
class PartialWritingSuggestionSalvageTest {
 private final CompositeWritingEvidenceValidator validator=new CompositeWritingEvidenceValidator(new ObjectMapper());
 private final PartialWritingSuggestionSalvage salvage=new PartialWritingSuggestionSalvage(validator);
 private final Evidence project=new Evidence("RESUME:9:PROJECT:0","APPLICANT_PROJECT","{\"name\":\"Example OS\",\"description\":\"Designed a modular full-stack system\",\"technologies\":[\"React\",\"TypeScript\",\"FastAPI\",\"PostgreSQL\"]}");
 private final Evidence job=new Evidence("JOB:9","AUTHORITATIVE_JOB_CONTEXT","{\"company\":\"Example Employer\",\"technologies\":[\"React\",\"TypeScript\",\"Python\",\"PostgreSQL\",\"Django\",\"Vue.js\"]}");
 private final Evidence summary=new Evidence("RESUME:9:SUMMARY","APPLICANT_SUMMARY","Full-stack experience using Python and React.");
 private final String topology="In the Example OS project I built the front end with React and TypeScript and connected it to a FastAPI back end using PostgreSQL";
 private final String overlap="I have experience with several of the technologies Example Employer uses, such as React, TypeScript, Python and PostgreSQL.";
 private List<Evidence> evidence(){return List.of(project,job,summary);}
 private Proposal proposal(String body){return new Proposal("RELATIONSHIP","Original",body,"Meaning",List.of(project.id(),job.id()),List.of(new Claim(topology,project.id(),"Original provider quotation")),"RELATIONSHIP_REPAIR");}
 private PartialWritingSuggestionSalvage.Attempt attempt(Proposal p,List<Evidence> current){return salvage.attempt(p,validator.evaluate(p,current),current,"SAVED_1",9L,null,"current-fingerprint");}
 @Test void removesAnUnsupportedSentenceAndRetainsExistingSupportedProse(){
  var p=proposal(topology+". "+overlap);String original=p.replacement();var result=attempt(p,evidence());
  assertThat(result.candidate()).isEqualTo(overlap);assertThat(result.validation().status()).isEqualTo(CurrentClaimValidator.Status.SUPPORTED);
  assertThat(result.removedSpans()).singleElement().satisfies(s->assertThat(s.text()).isEqualTo(topology+"."));
  assertThat(result.sourceProposalKey()).isEqualTo("SAVED_1");assertThat(result.sourceStepId()).isEqualTo(9L);assertThat(result.currentEvidenceFingerprint()).isEqualTo("current-fingerprint");
  assertThat(p.replacement()).isEqualTo(original);assertThat(p.claims().getFirst().supportingQuote()).isEqualTo("Original provider quotation");
  assertThat(result.candidate()).doesNotContain("connected","Django","Vue","exact stack","—");
 }
 @Test void savedDependentRelationshipCannotBeManufacturedIntoANewSentence(){
  var p=proposal(topology+", giving me practical experience with several of the technologies Example Employer uses, such as React, TypeScript, Python‑based services, and PostgreSQL.");
  var result=attempt(p,evidence());assertThat(result.candidate()).isNull();assertThat(result.outcome()).isEqualTo("WITHHELD");assertThat(result.removedSpans()).singleElement().satisfies(s->assertThat(s.text()).isEqualTo(topology.replace("In the Example OS project ","")));
 }
 @Test void employerRequirementsCannotRepairMissingApplicantPython(){var result=attempt(proposal(topology+". "+overlap),List.of(project,job));assertThat(result.candidate()).isNull();}
 @Test void unsupportedDurationOrExactStackCannotSurviveSubtraction(){for(String wording:List.of(overlap.replace("experience","3 years professional experience"),overlap.replace("experience","five years experience"),overlap.replace("several of the technologies","the exact stack"))){assertThat(attempt(proposal(topology+". "+wording),evidence()).candidate()).isNull();}}
 @Test void qualificationsAndUnknownTechnologiesCannotHideInsideAnOverlapList(){for(String wording:List.of(overlap.replace("experience","professional experience"),overlap.replace("PostgreSQL","PostgreSQL and ApolloGraphQL"))){assertThat(attempt(proposal(topology+". "+wording),evidence()).candidate()).isNull();}}
 @Test void noNewPredicatesOrTechnologiesAreIntroduced(){var result=attempt(proposal(topology+". "+overlap),evidence());assertThat(result.candidate()).isEqualTo(overlap);assertThat((topology+". "+overlap)).contains(result.candidate());}
}

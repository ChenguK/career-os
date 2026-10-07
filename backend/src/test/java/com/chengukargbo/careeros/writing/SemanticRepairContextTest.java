package com.chengukargbo.careeros.writing;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;
class SemanticRepairContextTest {
 @Test void currentFactsAndForbiddenMeaningPrecedeInferenceWithoutChangingAcceptedText(){
  String original="At Example Office I rebuilt the website.";
  var evidence=List.of(new Evidence("RESUME:999:EMPLOYMENT:0","APPLICANT_EMPLOYMENT","{\"employer\":\"Example Office\",\"responsibilities\":[\"Maintained an existing website\"]}"));
  var context=SemanticRepairContext.build(44L,original+"\n\nAccepted coordination passage.","No em dash",List.of(new CurrentWritingEvidenceService.DraftIssue(original,"SUPERSEDED","Current evidence is maintenance, not construction")),evidence);
  assertThat(context.targets()).singleElement().satisfies(t->{assertThat(t.repairMode()).isEqualTo(SemanticRepairContext.Mode.FACTUAL_REPAIR);assertThat(t.applicantEvidence()).isEqualTo(evidence);assertThat(t.supportedMeanings().toString()).contains("Maintained an existing website");assertThat(t.supersededMeanings()).contains(original);assertThat(t.prohibitedTransformations().toString()).contains("rebuilding","Employer requirements");});
  assertThat(context.acceptedSurroundingText()).contains("Accepted coordination passage").doesNotContain("I rebuilt");assertThat(evidence.getFirst().text()).contains("Maintained");
 }
 @Test void relationshipRepairSeparatesApplicantFactsFromEmployerNeeds(){
  var applicant=new Evidence("RESUME:777:PROJECT:0","APPLICANT_PROJECT","{\"name\":\"Project\",\"technologies\":[\"Framework A\"]}");
  var job=new Evidence("JOB:current","AUTHORITATIVE_JOB_CONTEXT","Requires Framework B");
  var context=SemanticRepairContext.build(2L,"I know your exact stack.","Conversational",List.of(new CurrentWritingEvidenceService.DraftIssue("I know your exact stack.","PARTIALLY_SUPPORTED","Framework B is unestablished")),List.of(applicant,job));
  assertThat(context.targets()).singleElement().satisfies(t->{assertThat(t.repairMode()).isEqualTo(SemanticRepairContext.Mode.RELATIONSHIP_REPAIR);assertThat(t.applicantEvidence()).containsExactly(applicant);assertThat(t.employerEvidence()).containsExactly(job);assertThat(t.unsupportedRelationships()).containsExactly("Framework B is unestablished");});
 }
 @Test void staleTargetsAndMissingCurrentFactsFailClosed(){assertThat(SemanticRepairContext.build(2L,"Accepted text","",List.of(new CurrentWritingEvidenceService.DraftIssue("Old text","SUPERSEDED","old")),List.of()).targets()).isEmpty();assertThatThrownBy(()->SemanticRepairContext.build(2L,"I rebuilt the site","",List.of(new CurrentWritingEvidenceService.DraftIssue("I rebuilt the site","SUPERSEDED","old")),List.of())).hasMessageContaining("cannot resolve current applicant facts");}
 @Test void validMeaningIsTypedAsParaphraseNotFactualRepair(){var source=new Evidence("RESUME:888:EMPLOYMENT:0","APPLICANT_EMPLOYMENT","{\"employer\":\"Example Office\",\"responsibilities\":[\"Maintained an existing website\"]}");var result=SemanticRepairContext.build(4L,"At Example Office I maintained an existing website.","Conversational",List.of(new CurrentWritingEvidenceService.DraftIssue("At Example Office I maintained an existing website.","SUPPORTED","Wording improvement only")),List.of(source));assertThat(result.targets()).singleElement().satisfies(t->{assertThat(t.repairMode()).isEqualTo(SemanticRepairContext.Mode.PARAPHRASE);assertThat(t.supersededMeanings()).isEmpty();});}
}

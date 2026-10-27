package com.chengukargbo.careeros.batch;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
class ApplicationBatchOutcomeTest {
 ApplicationBatchItem item(ApplicationBatchItem.State state,String code){var i=new ApplicationBatchItem(1L,2L,0);i.finish(state,null,code,"Fixture");return i;}
 @Test void submittedLabelAloneNeverProvesAutonomy(){assertThat(ApplicationBatchOutcome.classify(item(ApplicationBatchItem.State.SUBMITTED,"PROVIDER_SUBMISSION_ACCEPTED"),false,false,false)).isEqualTo("OTHER");}
 @Test void confirmedOutcomesRequireOperationEvidenceAndDistinguishAssistance(){var i=item(ApplicationBatchItem.State.SUBMITTED,"PROVIDER_SUBMISSION_ACCEPTED");assertThat(ApplicationBatchOutcome.classify(i,true,false,false)).isEqualTo("CONFIRMED_AUTONOMOUS");assertThat(ApplicationBatchOutcome.classify(i,true,true,false)).isEqualTo("CONFIRMED_WITH_ASSISTANCE");assertThat(ApplicationBatchOutcome.classify(i,true,false,true)).isEqualTo("SUBMISSION_UNCERTAIN");}
 @Test void blockersRemainDistinctFromGenericNeedsYou(){for(var pair:java.util.Map.of("JOB_ELIGIBILITY_CONFLICT","ELIGIBILITY_BLOCKED","PROVIDER_SUBMISSION_UNSUPPORTED","UNSUPPORTED_PROVIDER","BATCH_AUTHORIZATION_EXPIRED","AUTHORIZATION_REQUIRED").entrySet())assertThat(ApplicationBatchOutcome.classify(item(ApplicationBatchItem.State.WAITING_FOR_HUMAN,pair.getKey()),false,false,false)).isEqualTo(pair.getValue());assertThat(ApplicationBatchOutcome.classify(item(ApplicationBatchItem.State.WAITING_FOR_HUMAN,"QUESTION_HUMAN_REVIEW_REQUIRED"),false,false,false)).isEqualTo("NEEDS_YOU");assertThat(ApplicationBatchOutcome.classify(item(ApplicationBatchItem.State.FAILED,"PREPARATION_SESSION_FAILED"),false,false,false)).isEqualTo("TECHNICAL_FAILURE");}
}

package com.chengukargbo.careeros.writing;
import static org.assertj.core.api.Assertions.*;import org.junit.jupiter.api.Test;
class WritingInstructionClassifierTest{
 private final WritingInstructionClassifier classifier=new WritingInstructionClassifier();
 @Test void separatesPolicyFromRequestShape(){assertThat(classifier.classify("Complete this cover letter without AI assistance")).satisfies(v->{assertThat(v.policy()).isEqualTo(WritingContent.AiPolicy.AI_PROHIBITED);assertThat(v.requestType()).isEqualTo(WritingContent.RequestType.STANDARD_COVER_LETTER);});assertThat(classifier.classify("AI assistance is allowed. Tell us what you would want to build here").requestType()).isEqualTo(WritingContent.RequestType.TECHNICAL_RESPONSE);}
 @Test void unknownPolicyFailsClosedInsteadOfClaimingPermission(){assertThat(classifier.classify("Write a short note").policy()).isEqualTo(WritingContent.AiPolicy.AI_POLICY_UNKNOWN);}
}

package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.humanreview.QuestionAssistanceService;
class CoverLetterAuthorshipPolicyTest{
 @Test void explicitCurrentOfficialNoAiWordingCannotBeFullAssistance(){assertThat(QuestionAssistanceService.classify("Please, don't use AI.")).isEqualTo(QuestionAssistanceService.Mode.HUMAN_ONLY_NO_AI_ASSISTANCE);assertThat(QuestionAssistanceService.classify("Please do not use AI.")).isEqualTo(QuestionAssistanceService.Mode.HUMAN_ONLY_NO_AI_ASSISTANCE);}
 @Test void ownWordsRestrictionAndOrdinaryPromptsRetainExistingClassification(){assertThat(QuestionAssistanceService.classify("Please answer in your own words.")).isEqualTo(QuestionAssistanceService.Mode.LIMITED_HUMAN_AUTHORSHIP_ASSISTANCE);assertThat(QuestionAssistanceService.classify("Explain your documented project experience.")).isEqualTo(QuestionAssistanceService.Mode.FULL_AI_ASSISTANCE);}
}

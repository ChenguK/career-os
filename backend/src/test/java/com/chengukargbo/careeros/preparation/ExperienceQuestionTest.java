package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;
class ExperienceQuestionTest {
 @Test void aTextDurationControlDoesNotBecomeAnEssay(){var question=ExperienceQuestion.parse("How many years of professional experience do you have with JavaScript?",AnswerType.TEXT).orElseThrow();assertThat(question.narrative()).isFalse();assertThat(question.topic()).isEqualTo("JavaScript");}
 @Test void incompatibleNumericNarrativeAndOpaqueLabelsRemainUnsupported(){assertThat(ExperienceQuestion.parse("Describe your professional experience with JavaScript",AnswerType.NUMBER)).isEmpty();assertThat(ExperienceQuestion.parse("name:cards[opaque][field0]",AnswerType.TEXT)).isEmpty();assertThat(ExperienceQuestion.parse("How many years of professional experience do you have with JavaScript and React?",AnswerType.TEXT)).isEmpty();}
 @Test void exposureAndSensitiveDecisionsNeverBecomeDurations(){assertThat(ExperienceQuestion.parse("When did you first learn JavaScript?",AnswerType.TEXT)).isEmpty();assertThat(ExperienceQuestion.parse("Do you consent to a background check?",AnswerType.BOOLEAN)).isEmpty();assertThat(ExperienceQuestion.parse("Are you available to work business hours?",AnswerType.BOOLEAN)).isEmpty();}
 @Test void symbolsAndTechnologyIdentitiesRemainDistinct(){assertThat(ExperienceQuestion.topicKey("C++")).isNotEqualTo(ExperienceQuestion.topicKey("C"));assertThat(ExperienceQuestion.topicKey("React Native")).isNotEqualTo(ExperienceQuestion.topicKey("React"));assertThat(ExperienceQuestion.topicKey("JS")).isEqualTo("javascript");}
 @Test void theSameSkillIsRecognizedAcrossExplicitEmployerPhrasings(){for(String text:new String[]{"How many years of JavaScript experience?","How many years of JavaScript experience do you have?","Years of professional experience with JavaScript"})assertThat(ExperienceQuestion.parse(text,AnswerType.TEXT).orElseThrow().topic()).isEqualTo("JavaScript");assertThat(ExperienceQuestion.parse("Describe your professional JavaScript experience",AnswerType.TEXT).orElseThrow().narrative()).isTrue();assertThat(ExperienceQuestion.parse("How many years or months of professional experience do you have with JavaScript?",AnswerType.TEXT)).isEmpty();}

}

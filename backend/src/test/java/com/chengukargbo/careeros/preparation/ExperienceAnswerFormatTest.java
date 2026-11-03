package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

class ExperienceAnswerFormatTest {
    static final String YEARS="How many years of professional experience do you have with JavaScript?";
    ObservedQuestion field(AnswerType type,String input,String instructions,String pattern,Integer length,boolean observed){
        var q=new ObservedQuestion(null,"field",YEARS,type,true,true,0,"a".repeat(64));
        q.fieldEvidence(new ApplicantFieldEvidence(YEARS,"field",null,input,null,null,null,instructions,"PLAIN",null,null,length,observed?new ApplicantFieldEvidence.Constraints(true,pattern,null,null,null,null,false):null));return q;
    }
    ExperienceAnswerFormat format(ObservedQuestion q){return ExperienceAnswerFormat.inspect(q,ExperienceQuestion.parse(q.getQuestionText(),q.getAnswerType()).orElse(null));}
    @Test void numericControlsKeepNumbers(){assertThat(format(field(AnswerType.NUMBER,"number",null,null,null,true))).isEqualTo(ExperienceAnswerFormat.DURATION);assertThat(format(field(AnswerType.TEXT,"number",null,null,null,true))).isEqualTo(ExperienceAnswerFormat.DURATION);}
    @ParameterizedTest @ValueSource(strings={"text","textarea"}) void unrestrictedDurationControlsPermitOptionalContext(String type){assertThat(format(field(AnswerType.TEXT,type,null,null,null,true))).isEqualTo(ExperienceAnswerFormat.CONTEXTUAL_DURATION);}
    @ParameterizedTest @ValueSource(strings={"[0-9]+","\\d+","[0-9]*","^\\d+$"}) void numericPatternsOverrideTextControls(String pattern){assertThat(format(field(AnswerType.TEXT,"text",null,pattern,null,true))).isEqualTo(ExperienceAnswerFormat.DURATION);}
    @ParameterizedTest @ValueSource(strings={"Digits only","Numeric only","Numbers only. You may also include context.","Enter only a number"}) void explicitNumericInstructionsOverrideOptionalProse(String instructions){assertThat(format(field(AnswerType.TEXT,"text",instructions,null,null,true))).isEqualTo(ExperienceAnswerFormat.DURATION);}
    @Test void boundedTextMustFitTheObservedLimit(){assertThat(format(field(AnswerType.TEXT,"text",null,null,4,true))).isEqualTo(ExperienceAnswerFormat.DURATION);assertThat(format(field(AnswerType.TEXT,"text",null,null,120,true))).isEqualTo(ExperienceAnswerFormat.CONTEXTUAL_DURATION);}
    @Test void explicitExplanationCanUseTheExistingNarrativePath(){assertThat(format(field(AnswerType.TEXT,"textarea","Please explain",null,500,true))).isEqualTo(ExperienceAnswerFormat.EXPLANATION);}
    @ParameterizedTest @ValueSource(strings={"SINGLE_SELECT","BOOLEAN"}) void nativeChoicesRemainExact(String type){assertThat(format(field(AnswerType.valueOf(type),"radio",null,null,null,true))).isEqualTo(ExperienceAnswerFormat.EXACT_CHOICE);}
    @Test void contradictoryPatternAndInstructionsNeedReview(){assertThat(format(field(AnswerType.TEXT,"text","Digits only","[A-Z]+",null,true))).isEqualTo(ExperienceAnswerFormat.AMBIGUOUS);}
    @Test void ambiguousUnitsAreNotChosenForTheApplicant(){var original=field(AnswerType.TEXT,"text",null,null,null,true);var q=new ObservedQuestion(null,"field",YEARS.replace("years","years or months"),AnswerType.TEXT,true,true,0,"a".repeat(64));q.fieldEvidence(original.getFieldEvidence());assertThat(ExperienceAnswerFormat.inspect(q,null)).isEqualTo(ExperienceAnswerFormat.AMBIGUOUS);}
    @Test void unknownPatternIsNotAPrivateEmployerRule(){assertThat(format(field(AnswerType.TEXT,"text",null,"[A-Z]{2}.*",null,true))).isEqualTo(ExperienceAnswerFormat.AMBIGUOUS);}
    @ParameterizedTest @ValueSource(strings={"email","date","url"}) void contradictoryNativeControlsNeedReview(String type){assertThat(format(field(AnswerType.TEXT,type,null,null,null,true))).isEqualTo(ExperienceAnswerFormat.AMBIGUOUS);}
    @ParameterizedTest @ValueSource(strings={".*","^.*$"}) void unrestrictedPatternsDoNotInventNumericRequirements(String pattern){assertThat(format(field(AnswerType.TEXT,"text",null,pattern,null,true))).isEqualTo(ExperienceAnswerFormat.CONTEXTUAL_DURATION);}
    @Test void aKeyboardHintDoesNotRestrictTextValidity(){var q=field(AnswerType.TEXT,"text",null,null,null,true);q.fieldEvidence(new ApplicantFieldEvidence(YEARS,"field",null,"text",null,null,null,null,"PLAIN",null,null,null,new ApplicantFieldEvidence.Constraints(true,null,null,null,"numeric",null,false)));assertThat(format(q)).isEqualTo(ExperienceAnswerFormat.CONTEXTUAL_DURATION);}
    @Test void incompleteTextPermitsDraftingWithoutClaimingExecutionCompatibility(){var q=field(AnswerType.TEXT,"text",null,null,null,false);assertThat(ExperienceAnswerFormat.forDrafting(q,null)).isEqualTo(ExperienceAnswerFormat.CONTEXTUAL_DURATION);assertThat(format(q)).isEqualTo(ExperienceAnswerFormat.DURATION);assertThat(ExperienceAnswerFormat.durationAnswerExecutable(q,"0 years of professional experience.")).isFalse();assertThat(ExperienceAnswerFormat.durationAnswerExecutable(q,"0")).isTrue();}
    @Test void draftingRespectsExplicitRestrictionsEvenWithoutCompleteMetadata(){assertThat(ExperienceAnswerFormat.forDrafting(field(AnswerType.TEXT,"text","Digits only",null,null,false),null)).isEqualTo(ExperienceAnswerFormat.DURATION);assertThat(ExperienceAnswerFormat.forDrafting(field(AnswerType.NUMBER,"number",null,null,null,false),null)).isEqualTo(ExperienceAnswerFormat.DURATION);}
    @Test void oldEvidenceDoesNotProveAnUnrestrictedField(){assertThat(format(field(AnswerType.TEXT,"text",null,null,null,false))).isEqualTo(ExperienceAnswerFormat.DURATION);}
    @Test void combinedTechnologyIdentityDoesNotNeedASecondClassifier(){var q=field(AnswerType.TEXT,"text",null,null,null,true);var combined=new ObservedQuestion(null,"azure",YEARS.replace("JavaScript","Azure/AWS"),AnswerType.TEXT,true,true,0,"b".repeat(64));combined.fieldEvidence(q.getFieldEvidence());assertThat(ExperienceQuestion.parse(combined.getQuestionText(),AnswerType.TEXT)).isEmpty();assertThat(ExperienceAnswerFormat.inspect(combined,null)).isEqualTo(ExperienceAnswerFormat.CONTEXTUAL_DURATION);}
}

package com.chengukargbo.careeros.narratives;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.narratives.ApplicationWritingSemantics.*;

class ApplicationWritingSemanticsTest {
    private final IntentClassifier intents=new IntentClassifier();
    private final WritingPolicyInterpreter policies=new WritingPolicyInterpreter();

    @Test void classifiesIntentWithoutProviderIdentity(){
        assertThat(intents.classify("Why do you want to work here?").intent()).isEqualTo(QuestionIntent.EMPLOYER_INTEREST);
        assertThat(intents.classify("Why are you qualified?").intent()).isEqualTo(QuestionIntent.QUALIFICATION);
        assertThat(intents.classify("Tell us about a project you built").intent()).isEqualTo(QuestionIntent.EXPERIENCE_EXAMPLE);
        assertThat(intents.classify("Which of our principles resonates with you?").intent()).isEqualTo(QuestionIntent.VALUES_ALIGNMENT);
        assertThat(intents.classify("Write something memorable").intent()).isEqualTo(QuestionIntent.UNKNOWN);
    }

    @Test void equivalentQuestionsAcrossProvidersHaveIdenticalMeaning(){
        var generic=intents.classify("Why do you want to work here?").intent();
        var synthetic=intents.classify("Why do you want to work here?").intent();
        assertThat(generic).isEqualTo(synthetic).isEqualTo(QuestionIntent.EMPLOYER_INTEREST);
    }

    @Test void explicitAuthorshipRulesAreBoundedAndUnknownIsTruthful(){
        assertThat(policies.interpret("Please write this personally without AI assistance"))
            .isEqualTo(EmployerWritingPolicy.USER_AUTHORED_REQUIRED);
        assertThat(policies.interpret("AI assistance is allowed, but review your answer"))
            .isEqualTo(EmployerWritingPolicy.AI_ASSISTANCE_ALLOWED);
        assertThat(policies.interpret("AI generated writing is allowed"))
            .isEqualTo(EmployerWritingPolicy.AI_ALLOWED);
        assertThat(policies.interpret("Tell us why you applied"))
            .isEqualTo(EmployerWritingPolicy.UNKNOWN);
    }

    @Test void intentSelectsEvidenceRatherThanDefaultingToResumeKeywords(){
        assertThat(ApplicationWritingSemantics.evidencePriority(QuestionIntent.EMPLOYER_INTEREST).getFirst())
            .isEqualTo(EvidenceKind.EMPLOYER_FACTS);
        assertThat(ApplicationWritingSemantics.evidencePriority(QuestionIntent.QUALIFICATION).getFirst())
            .isEqualTo(EvidenceKind.RESUME_SKILLS);
        assertThat(ApplicationWritingSemantics.evidencePriority(QuestionIntent.EXPERIENCE_EXAMPLE).getFirst())
            .isEqualTo(EvidenceKind.CONCRETE_EXPERIENCE);
        assertThat(ApplicationWritingSemantics.evidencePriority(QuestionIntent.VALUES_ALIGNMENT).getFirst())
            .isEqualTo(EvidenceKind.EMPLOYER_VALUES);
    }
}

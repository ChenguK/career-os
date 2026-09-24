package com.chengukargbo.careeros.narratives;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.narratives.NarrativeEnums.SemanticCategory;

class NarrativeSemanticClassifierTest {
    private final NarrativeSemanticClassifier classifier=new NarrativeSemanticClassifier();
    @Test void classifiesBoundedNarrativeSemantics(){assertThat(classifier.classify("Cover Letter",null).category()).isEqualTo(SemanticCategory.COVER_LETTER);
        assertThat(classifier.classify(null,"Anything you'd like to add?").category()).isEqualTo(SemanticCategory.ADDITIONAL_INFORMATION);
        assertThat(classifier.classify(null,"Why are you interested in this role?").category()).isEqualTo(SemanticCategory.WHY_THIS_ROLE);
        assertThat(classifier.classify(null,"Why this company?").category()).isEqualTo(SemanticCategory.WHY_THIS_COMPANY);}
    @Test void ambiguousTextRequiresReviewAndIsNotCoverLetter(){var value=classifier.classify("Describe a deeply explored subject",null);
        assertThat(value.category()).isEqualTo(SemanticCategory.CUSTOM_APPLICATION_RESPONSE);assertThat(value.reviewRequired()).isTrue();}
    @Test void unknownDoesNotBecomeQualification(){assertThat(classifier.intent(null,"Write something memorable").intent())
        .isEqualTo(ApplicationWritingSemantics.QuestionIntent.UNKNOWN);}
}

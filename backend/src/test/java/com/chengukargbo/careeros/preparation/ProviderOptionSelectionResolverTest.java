package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class ProviderOptionSelectionResolverTest {
    @Test void localBooleanBecomesExecutableOnlyAfterOneActualEmployerOptionMatches(){
        var q=question();when(q.getAnswerType()).thenReturn(com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.SINGLE_SELECT);when(q.getQuestionText()).thenReturn("Have you ever been employed by Example Foundation?");
        assertThat(resolver.resolve(q,"false").available()).isFalse();
        doReturn(List.of(option("yes-id","Y","Yes"),option("no-id","N","No"))).when(q).getOptions();
        assertThat(resolver.resolve(q,"false").executableValue()).isEqualTo("{\"externalOptionId\":\"no-id\",\"value\":\"N\"}");
        doReturn(List.of(option("no-1","N1","No"),option("no-2","N2","No"))).when(q).getOptions();
        assertThat(resolver.resolve(q,"false").available()).isFalse();
        var context=mock(com.chengukargbo.careeros.questions.QuestionContext.class);when(context.classification()).thenReturn(com.chengukargbo.careeros.questions.QuestionContext.FormClassification.SURVEY);when(q.getContext()).thenReturn(context);
        doReturn(List.of(option("no-id","N","No"))).when(q).getOptions();
        assertThat(resolver.resolve(q,"false").available()).isFalse();
    }
    private final ProviderOptionSelectionResolver resolver=new ProviderOptionSelectionResolver(new ObjectMapper());

    @Test void resolvesTwoStructurallyDifferentProvidersThroughTheSameContract(){
        var a=question(option("opaque-a","provider-a","Engineer"));
        var b=question(option("urn:choice:7","choice-7","Engineer"));
        assertThat(resolver.resolve(a,"Engineer").executableValue()).isEqualTo("{\"externalOptionId\":\"opaque-a\",\"value\":\"provider-a\"}");
        assertThat(resolver.resolve(b,"choice-7").executableValue()).isEqualTo("{\"externalOptionId\":\"urn:choice:7\",\"value\":\"choice-7\"}");
    }

    @Test void preservesAndValidatesAnExistingStructuredSelection(){var q=question(option("stable","on","Yes"));
        assertThat(resolver.resolve(q,"{\"externalOptionId\":\"stable\",\"value\":\"on\"}").available()).isTrue();
        assertThat(resolver.resolve(q,"{\"externalOptionId\":\"stable\",\"value\":\"drifted\"}").available()).isFalse();}

    @Test void failsClosedForNoMatchDuplicateLabelAndDuplicateValue(){
        assertThat(resolver.resolve(question(option("a","1","One")),"Missing").available()).isFalse();
        assertThat(resolver.resolve(question(option("a","1","Same"),option("b","2","Same")),"Same").available()).isFalse();
        assertThat(resolver.resolve(question(option("a","same","One"),option("b","same","Two")),"same").available()).isFalse();
    }

    private ObservedQuestion question(ObservedOption...options){ObservedQuestion q=mock(ObservedQuestion.class);when(q.getOptions()).thenReturn(List.of(options));return q;}
    private ObservedOption option(String id,String value,String label){ObservedOption o=mock(ObservedOption.class);when(o.getExternalOptionId()).thenReturn(id);when(o.getOptionValue()).thenReturn(value);when(o.getOptionLabel()).thenReturn(label);when(o.isActive()).thenReturn(true);return o;}
}

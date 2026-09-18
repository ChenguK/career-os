package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.util.List;import org.junit.jupiter.api.Test;import com.chengukargbo.careeros.common.exception.BusinessValidationException;
class ExactObservedOptionResolverTest{
 private ObservedOption option(String id,String value){var o=mock(ObservedOption.class);when(o.isActive()).thenReturn(true);when(o.getExternalOptionId()).thenReturn(id);when(o.getOptionValue()).thenReturn(value);return o;}
 @Test void exactCanonicalValueRelocatesOnlyUniqueStableOption(){var q=mock(ObservedQuestion.class);ObservedOption yes=option("provider:yes","Yes"),no=option("provider:no","No");when(q.getOptions()).thenReturn(List.of(yes,no));assertThat(new ExactObservedOptionResolver().resolve(q,"Yes")).isSameAs(yes);}
 @Test void duplicatedValueFailsClosedRatherThanFirstMatch(){var q=mock(ObservedQuestion.class);var choices=List.of(option("a","on"),option("b","on"));when(q.getOptions()).thenReturn(choices);assertThatThrownBy(()->new ExactObservedOptionResolver().resolve(q,"on")).isInstanceOf(BusinessValidationException.class).hasMessageContaining("ambiguous");}
 @Test void displayLabelCannotSubstituteForExactProviderValue(){var q=mock(ObservedQuestion.class);var o=option("provider:NY","NY");when(o.getOptionLabel()).thenReturn("New York");when(q.getOptions()).thenReturn(List.of(o));assertThatThrownBy(()->new ExactObservedOptionResolver().resolve(q,"New York")).isInstanceOf(BusinessValidationException.class);}
}

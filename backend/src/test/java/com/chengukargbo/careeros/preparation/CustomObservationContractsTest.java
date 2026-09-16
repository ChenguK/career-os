package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;import java.util.*;import org.junit.jupiter.api.Test;import static com.chengukargbo.careeros.preparation.ObservationDtos.*;import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;
class CustomObservationContractsTest {
 private SnapshotInput input(Requiredness state,boolean required){return new SnapshotInput(null,List.of(new QuestionInput("provider:field","Sanitized field",AnswerType.TEXT,required,0,List.of())),List.of(),new CustomObservationContract("fixture-v1","provider:form",List.of(new ContractControl("provider:field",state,null,null,null)),List.of(),true,"provider:submit",0));}
 @Test void serializesOnlyNormalizedContract(){assertThat(CustomObservationContracts.validateAndSerialize(input(Requiredness.REQUIRED,true))).contains("REQUIRED","provider:field").doesNotContain("Sanitized field");}
 @Test void unknownDoesNotBecomeOptional(){assertThatThrownBy(()->CustomObservationContracts.validateAndSerialize(input(Requiredness.UNKNOWN,false))).hasMessageContaining("unresolved");}
 @Test void mismatchedRequirednessFails(){assertThatThrownBy(()->CustomObservationContracts.validateAndSerialize(input(Requiredness.REQUIRED,false))).hasMessageContaining("unresolved");}
 @Test void unresolvedConditionFails(){assertThatThrownBy(()->CustomObservationContracts.validateAndSerialize(input(Requiredness.CONDITIONAL,false))).hasMessageContaining("unresolved");}
 @Test void absentFileSizeDoesNotChangeExistingContractSerialization(){assertThat(CustomObservationContracts.validateAndSerialize(input(Requiredness.REQUIRED,true))).doesNotContain("maxFileSize");}
}

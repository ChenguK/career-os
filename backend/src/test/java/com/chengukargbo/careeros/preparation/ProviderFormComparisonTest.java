package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import static com.chengukargbo.careeros.preparation.ProviderFormDtos.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;
import tools.jackson.databind.ObjectMapper;
class ProviderFormComparisonTest {
 @Test void coreIndependentlyDetectsAllFourRequirednessCorrectionsAndMissingAnswers(){
  var ids=List.of("670a3ba1-90a9-4055-be41-c24e8e47e497","question_8004973006","question_8004974006","eb6310fc-9439-418a-bd78-75d4095d91c2");
  var old=ids.stream().map(id->new ObservationDtos.QuestionResponse(1L,1L,id,"Decision",AnswerType.BOOLEAN,false,"application",true,0,"a".repeat(64),List.of())).toList();
  var current=ids.stream().map(id->new ObservationDtos.QuestionInput(id,"Decision",AnswerType.BOOLEAN,true,"application",0,List.of())).toList();
  var contract=new Contract(null,1L,null,1L,1L,1L,"a".repeat(64),"ASHBY",null,old,List.of(),List.of(),INSPECTION_POLICY,SAFETY_PROTOCOL,45000,true,false,false,false,false);
  var result=ProviderFormComparison.compare(contract,new ObservationDtos.SnapshotInput(null,current,List.of()));
  assertThat(result.stream().filter(d->d.category()==Category.REQUIREDNESS_CHANGED)).hasSize(4);assertThat(result.stream().filter(d->d.category()==Category.MISSING_APPROVED_REQUIRED_ANSWER)).hasSize(4);
 }
 @Test void newHiddenRequiredQuestionCannotDisappearIntoInactivePreparation(){var contract=new Contract(null,1L,null,1L,1L,1L,"a".repeat(64),"ASHBY",null,List.of(),List.of(),List.of(),INSPECTION_POLICY,SAFETY_PROTOCOL,45000,true,false,false,false,false);var q=new ObservationDtos.QuestionInput("new","New",AnswerType.TEXT,true,"application",0,List.of(),ObservationDtos.Availability.HIDDEN);assertThat(ProviderFormComparison.compare(contract,new ObservationDtos.SnapshotInput(null,List.of(q),List.of()))).extracting(Diagnostic::category).contains(Category.QUESTION_NOT_OBSERVABLE);}
 @Test void diagnosticVersionTwoRoundTripsBoundedTypedRequestEvidence(){var mapper=new ObjectMapper();var evidence=new InspectionEvidence(INSPECTION_POLICY,InspectionPhase.HYDRATION,NavigationState.LOADED,ExtractionState.INCOMPLETE,200,List.of(new RequestEvidence(RequestMethod.POST,RequestOrigin.PROVIDER,RequestRoute.GRAPHQL,RequestClass.GRAPHQL_QUERY_UNVERIFIED,false,Hydration.UNKNOWN,"b".repeat(64))));var diagnostic=new Diagnostic(2,Stage.FORM_INSPECTION,Category.INSPECTION_REQUEST_BLOCKED,null,ItemKind.FORM,null,Control.UNKNOWN,Control.UNKNOWN,null,null,null,null,null,null,true,true,true,null,List.of(),evidence);assertThat(mapper.readValue(mapper.writeValueAsString(diagnostic),Diagnostic.class)).isEqualTo(diagnostic);}
}

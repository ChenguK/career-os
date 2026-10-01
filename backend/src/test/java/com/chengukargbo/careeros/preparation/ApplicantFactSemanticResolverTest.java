package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;
class ApplicantFactSemanticResolverTest {
 private final ApplicantFactSemanticResolver resolver=new ApplicantFactSemanticResolver();
 @Test void canonicalizesEquivalentProviderNeutralContactWording(){
  for(String label:new String[]{"LinkedIn","LinkedIn Profile","Your LinkedIn URL","Please provide your LinkedIn profile link","LinkedIn website address"})assertThat(resolver.resolve(label,AnswerType.TEXT).canonicalKey()).isEqualTo("linkedin_url");
  for(String label:new String[]{"Phone","Phone number","Your mobile number","Please provide your telephone contact number"})assertThat(resolver.resolve(label,AnswerType.TEXT).canonicalKey()).isEqualTo("phone");
 }
 @Test void ambiguousJudgmentsCompositeAndIncompatibleControlsStayHuman(){for(String label:new String[]{"Phone or email","Emergency contact phone","How many years of Python experience?","What frontend frameworks do you have the most experience with?","LinkedIn password"})assertThat(resolver.resolve(label,AnswerType.TEXT).requiresHumanConfirmation()).isTrue();assertThat(resolver.resolve("Phone",AnswerType.NUMBER).requiresHumanConfirmation()).isTrue();}
}

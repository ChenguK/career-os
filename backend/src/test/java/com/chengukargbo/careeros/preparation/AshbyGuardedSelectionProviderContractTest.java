package com.chengukargbo.careeros.preparation;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import com.chengukargbo.careeros.questions.QuestionContext;

class AshbyGuardedSelectionProviderContractTest {
 private final AshbyGuardedSelectionProviderContract contract=new AshbyGuardedSelectionProviderContract();
 private QuestionContext context(String provider,String job,String section,String version,String confidence){return new QuestionContext(QuestionContext.FormClassification.SURVEY,provider,job,"survey-definition",section,"","gender","gender",version,confidence);}
 @Test void optsInOnlyToClassifiedAshbyRadioSelection(){
  assertThat(contract.matches(context("ASHBY","fixture/11111111-1111-4111-8111-111111111111","section:0","ASHBY_FORM_CLASSIFICATION_V1","VERIFIED"))).isTrue();
  assertThat(contract.version()).isEqualTo("ASHBY_RENDERED_RADIO_V2");
  assertThat(contract.supports("SINGLE_SELECT")).isTrue();
  assertThat(contract.supports("MULTI_SELECT")).isFalse();
  assertThat(contract.explicitOptionalSkipSupported()).isTrue();
 }
 @Test void rejectsUnverifiedOrMalformedIdentity(){
  assertThat(contract.matches(null)).isFalse();
  assertThat(contract.matches(context("GREENHOUSE","fixture/11111111-1111-4111-8111-111111111111","section:0","ASHBY_FORM_CLASSIFICATION_V1","VERIFIED"))).isFalse();
  assertThat(contract.matches(context("ASHBY","fixture/------------------------------------","section:0","ASHBY_FORM_CLASSIFICATION_V1","VERIFIED"))).isFalse();
  assertThat(contract.matches(context("ASHBY","fixture/11111111-1111-4111-8111-111111111111","unknown","ASHBY_FORM_CLASSIFICATION_V1","VERIFIED"))).isFalse();
  assertThat(contract.matches(context("ASHBY","fixture/11111111-1111-4111-8111-111111111111","section:0","UNVERIFIED","VERIFIED"))).isFalse();
 }
}

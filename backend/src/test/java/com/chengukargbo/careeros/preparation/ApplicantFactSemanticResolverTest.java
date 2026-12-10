package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.util.Map;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;
class ApplicantFactSemanticResolverTest {
 @Test void boundedFactualBooleansAreIndependentOfEmployerAndProvider(){
  for(String text:new String[]{"Have you ever been employed by Example Foundation or a member organization?","Do you have a Bachelor’s degree in English, Computer Science or related field, or can substitute with 4 additional years of technical writing experience?"})assertThat(ApplicantFactSemanticResolver.factualBoolean(text)).as(text).isTrue();
  for(String text:new String[]{"Choose your highest degree","Have you ever been employed by Example? If yes, provide dates.","Which organization employed you?"})assertThat(ApplicantFactSemanticResolver.factualBoolean(text)).as(text).isFalse();
 }
 @Test void ordinaryEligibilityExplanationDoesNotHideTheUnderlyingQuestion(){
  String label="Are you legally authorized to work in the United States?\nYou will be required to provide proof of your identity and employment eligibility if you are hired.";
  assertThat(resolver.resolve(label,AnswerType.SINGLE_SELECT).canonicalKey()).isEqualTo("work_authorization");
  for(String extra:new String[]{"Do you certify this answer?","Without employer sponsorship.","You must be a United States citizen."})
   assertThat(resolver.resolve(label+" "+extra,AnswerType.SINGLE_SELECT).requiresHumanConfirmation()).isTrue();
 }
 private final ApplicantFactSemanticResolver resolver=new ApplicantFactSemanticResolver();
 @Test void canonicalizesEquivalentProviderNeutralContactWording(){
  for(String label:new String[]{"LinkedIn","LinkedIn Profile","Your LinkedIn URL","Please provide your LinkedIn profile link","LinkedIn website address"})assertThat(resolver.resolve(label,AnswerType.TEXT).canonicalKey()).isEqualTo("linkedin_url");
  for(String label:new String[]{"Phone","Phone number","Your mobile number","Please provide your telephone contact number"})assertThat(resolver.resolve(label,AnswerType.TEXT).canonicalKey()).isEqualTo("phone");
 }
 @Test void ambiguousJudgmentsCompositeAndIncompatibleControlsStayHuman(){for(String label:new String[]{"Phone or email","Emergency contact phone","What frontend frameworks do you have the most experience with?","LinkedIn password"})assertThat(resolver.resolve(label,AnswerType.TEXT).requiresHumanConfirmation()).isTrue();assertThat(resolver.resolve("Phone",AnswerType.NUMBER).requiresHumanConfirmation()).isTrue();}
 @Test void universalLabelsAndTechnicalControlsUseOneContract(){
  Map<String,String> examples=Map.ofEntries(Map.entry("Email Address","email"),Map.entry("Contact Email","email"),Map.entry("name:email","email"),Map.entry("name:phone","phone"),Map.entry("name:name","full_name"),Map.entry("Given Name","first_name"),Map.entry("Surname","last_name"),Map.entry("Family Name","last_name"),Map.entry("Preferred name","preferred_name"),Map.entry("ZIP code","postal_code"),Map.entry("Country","country"),Map.entry("name:urls[LinkedIn]","linkedin_url"),Map.entry("name:urls[Portfolio]","portfolio_url"),Map.entry("GitHub Profile","github_url"));
  examples.forEach((label,key)->assertThat(resolver.resolve(label,AnswerType.TEXT,label,null).canonicalKey()).as(label).isEqualTo(key));
 }
 @Test void nativeMetadataCanIdentifyAnOpaqueControlButNeverOverrideMeaning(){
  assertThat(resolver.resolve("id:q123",AnswerType.TEXT,"id:q123",new ApplicantFieldEvidence(null,"q123","q123","email","email")).canonicalKey()).isEqualTo("email");
  for(String label:new String[]{"Reference email","Emergency contact phone","Previous address","Legal name","Previous employer","Project portfolio URL","Email or phone","Consent to contact by email"})
   assertThat(resolver.resolve(label,AnswerType.TEXT,"id:email",new ApplicantFieldEvidence(label,"email","email","email","email")).requiresHumanConfirmation()).as(label).isTrue();
  assertThat(resolver.resolve("Email",AnswerType.TEXT,"email",new ApplicantFieldEvidence("Email","email",null,"tel","tel")).requiresHumanConfirmation()).isTrue();
  assertThat(resolver.resolve("Email",AnswerType.TEXT,"id:q",new ApplicantFieldEvidence("Email","reference_email","q","email","email")).requiresHumanConfirmation()).isTrue();
  assertThat(resolver.resolve("name:reference_email",AnswerType.TEXT,"name:reference_email",new ApplicantFieldEvidence(null,"reference_email",null,"email","email")).requiresHumanConfirmation()).isTrue();
 }
 @Test void conditionsAndSensitiveWordingAreNeverFlattened(){
  assertThat(resolver.resolve("Are you authorized to work in Canada?",AnswerType.BOOLEAN).canonicalKey()).isEqualTo("work_authorization");
  for(String label:new String[]{"Are you authorized to work in the United States without sponsorship?","Veteran status","Disability","Race","Gender","Salary expectations","Willing to relocate","Years of React experience","Why this company?"})assertThat(resolver.resolve(label,AnswerType.TEXT).requiresHumanConfirmation()).as(label).isTrue();
 }
 @Test void aNativeLocationSelectionStillRequiresAnExactCanonicalMeaning(){assertThat(resolver.resolve("Country",AnswerType.SINGLE_SELECT).canonicalKey()).isEqualTo("country");assertThat(resolver.resolve("Phone",AnswerType.SINGLE_SELECT).requiresHumanConfirmation()).isTrue();assertThat(resolver.resolve("Country of work authorization",AnswerType.SINGLE_SELECT).requiresHumanConfirmation()).isTrue();}
 @Test void multilineAccessibleLabelsAreOrdinaryEvidence(){var evidence=new ApplicantFieldEvidence("Contact\n Email", "email", "email", "email", "email");assertThat(evidence.accessibleLabel()).isEqualTo("Contact Email");assertThatCode(evidence::validate).doesNotThrowAnyException();assertThat(resolver.resolve("Contact\n Email",AnswerType.TEXT,"id:email",evidence).canonicalKey()).isEqualTo("email");}
 @Test void anEmailLabelInsideAReferenceSectionDoesNotMeanTheApplicantsEmail(){var evidence=new ApplicantFieldEvidence("Email", "q17", "q17", "email", "email", "References");assertThat(resolver.resolve("Email",AnswerType.TEXT,"id:q17",evidence).requiresHumanConfirmation()).isTrue();}
 @Test void aConditionalBooleanControlStillUsesScopedApprovedAnswerAuthority(){String text="Are you authorized to work in the United States?";assertThat(resolver.resolve(text,AnswerType.BOOLEAN,"authorization",new ApplicantFieldEvidence(text,"authorization",null,"checkbox",null)).canonicalKey()).isEqualTo("work_authorization");assertThat(resolver.resolve("Phone",AnswerType.TEXT,"phone",new ApplicantFieldEvidence("Phone","phone",null,"checkbox",null)).requiresHumanConfirmation()).isTrue();}
 @Test void aVoluntaryDisclosureOrBirthCountryIsNotAnOrdinaryLocationFact(){assertThat(resolver.resolve("Country",AnswerType.SINGLE_SELECT,"country",new ApplicantFieldEvidence("Country","country",null,"select",null,"Voluntary demographic information")).requiresHumanConfirmation()).isTrue();assertThat(resolver.resolve("Country",AnswerType.SINGLE_SELECT,"birth_country",new ApplicantFieldEvidence("Country","birth_country",null,"select",null)).requiresHumanConfirmation()).isTrue();}
}

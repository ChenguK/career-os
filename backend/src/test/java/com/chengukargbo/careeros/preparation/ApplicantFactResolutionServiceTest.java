package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.*;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;
import com.chengukargbo.careeros.resume.*;
class ApplicantFactResolutionServiceTest {
 @Test void writingThresholdUsesTheSelectedCurrentResumeAndKeepsItsEvidence(){
  String text="Do you have three (3) years of professional experience as a technical writer or related writing experience?";
  when(q.getQuestionText()).thenReturn(text);when(q.getAnswerType()).thenReturn(AnswerType.SINGLE_SELECT);
  var role=new StructuredResume.Employment("Fixture employer","Assistant",null,"Nov. 2022","Present",true,List.of("Create procedural manuals."),List.of(),List.of(),new StructuredResume.Provenance(1,3,"EXPERIENCE"));
  when(resumes.requireStructure(2L)).thenReturn(structure(List.of(),List.of(role)));
  assertThat(facts.identify(q).canonicalKey()).isEqualTo("writing_qualification");
  assertThat(facts.resolve(q,"writing_qualification")).satisfies(a->{assertThat(a.safeValue()).isEqualTo("Yes");assertThat(a.components()).hasSize(1);});
  when(resumes.requireStructure(2L)).thenThrow(new com.chengukargbo.careeros.common.exception.BusinessValidationException("stale"));
  assertThat(facts.resolve(q,"writing_qualification").available()).isFalse();
 }
 @Test void browserReferenceChecksTheExistingResumeAuthorityToo(){
  when(q.getQuestionText()).thenReturn("Degree");when(q.getAnswerType()).thenReturn(AnswerType.SINGLE_SELECT);
  var credential=new StructuredResume.Education("Fixture School","Bachelor of Science in Computer Science",null,null,null,null,new StructuredResume.Provenance(1,2,"Education"));
  when(resumes.requireStructure(2L)).thenReturn(structure(List.of(credential),List.of()));
  assertThat(facts.referenceValue(q)).isEqualTo(credential.credential());
  when(resumes.requireStructure(2L)).thenThrow(new com.chengukargbo.careeros.common.exception.BusinessValidationException("stale"));
  assertThat(facts.referenceValue(q)).isNull();
 }
 final PreparationAuthorityService authority=mock(PreparationAuthorityService.class);
 final ApplicantFactResolutionService facts=new ApplicantFactResolutionService(new ApplicantFactSemanticResolver(),authority,mock(FormObservationSnapshotRepository.class),mock(ObservedQuestionRepository.class));
 final com.chengukargbo.careeros.generation.ApplicantResumeContextResolver contexts=mock(com.chengukargbo.careeros.generation.ApplicantResumeContextResolver.class);
 final ResumeExtractionService resumes=mock(ResumeExtractionService.class);
 final com.chengukargbo.careeros.applications.ApplicationRepository apps=mock(com.chengukargbo.careeros.applications.ApplicationRepository.class);
 final ObservedQuestion q=mock(ObservedQuestion.class,RETURNS_DEEP_STUBS);
 @BeforeEach void setup(){when(q.getContext()).thenReturn(null);when(q.getFieldEvidence()).thenReturn(null);when(authority.resolve(any(),any())).thenReturn(new PreparationAuthorityService.Authority(PreparationAuthorityService.Source.NO_TRUSTED_ANSWER,false,null));when(authority.resolve((String)null)).thenReturn(new PreparationAuthorityService.Authority(PreparationAuthorityService.Source.NO_TRUSTED_ANSWER,false,null));facts.lifecycle(null,null,null,apps);facts.professional(contexts,resumes);when(q.getQuestionText()).thenReturn("Degree");when(q.getAnswerType()).thenReturn(AnswerType.TEXT);when(q.getSnapshot().getFormTarget().getApplication().getId()).thenReturn(1L);var app=mock(com.chengukargbo.careeros.applications.Application.class);when(apps.findById(1L)).thenReturn(Optional.of(app));var material=mock(com.chengukargbo.careeros.materials.CareerMaterial.class);when(material.getId()).thenReturn(2L);when(contexts.resolve(app)).thenReturn(material);}
 StructuredResume structure(List<StructuredResume.Education> education,List<StructuredResume.Employment> employment){return new StructuredResume(null,null,List.of(),employment,education,List.of(),List.of());}
 @Test void exactSingularCredentialIsCopiedWithoutRewriting(){var credential=new StructuredResume.Education("Fixture School","Bachelor of Science in Computer Science",null,null,null,null,new StructuredResume.Provenance(1,2,"Education"));when(resumes.requireStructure(2L)).thenReturn(structure(List.of(credential),List.of()));assertThat(facts.resolve(q,"education_credential")).satisfies(a->{assertThat(a.safeValue()).isEqualTo(credential.credential());assertThat(a.source()).isEqualTo(PreparationAuthorityService.Source.VERIFIED_RESUME);});when(resumes.requireStructure(2L)).thenReturn(structure(List.of(credential,credential),List.of()));assertThat(facts.resolve(q,"education_credential").available()).isFalse();}
 @Test void currentRoleRequiresOneExplicitlyCurrentRecord(){when(q.getQuestionText()).thenReturn("Current employer");var role=new StructuredResume.Employment("Exact employer","Exact title",null,"2020-01",null,true,List.of(),List.of(),List.of(),new StructuredResume.Provenance(1,2,"Experience"));when(resumes.requireStructure(2L)).thenReturn(structure(List.of(),List.of(role)));assertThat(facts.resolve(q,"current_employer").safeValue()).isEqualTo(role.employer());when(resumes.requireStructure(2L)).thenReturn(structure(List.of(),List.of(role,role)));assertThat(facts.resolve(q,"current_employer").available()).isFalse();}
 @Test void staleResumeAndAmbiguousProfessionalWordingRemainUnresolved(){when(resumes.requireStructure(2L)).thenThrow(new com.chengukargbo.careeros.common.exception.BusinessValidationException("stale"));assertThat(facts.resolve(q,"education_credential").available()).isFalse();when(q.getQuestionText()).thenReturn("Highest degree or equivalent experience");assertThat(facts.identify(q).requiresHumanConfirmation()).isTrue();}
 @Test void invalidContactValuesCannotBecomeReadyMerelyBecauseTheirSourceIsVerified(){when(q.getQuestionText()).thenReturn("Email");when(authority.resolve("email","Email")).thenReturn(new PreparationAuthorityService.Authority(PreparationAuthorityService.Source.VERIFIED_APPLICANT_PROFILE,true,"invalid"));assertThat(facts.resolve(q,"email").available()).isFalse();when(q.getQuestionText()).thenReturn("Phone");when(authority.resolve("phone","Phone")).thenReturn(new PreparationAuthorityService.Authority(PreparationAuthorityService.Source.VERIFIED_APPLICANT_PROFILE,true,"555"));assertThat(facts.resolve(q,"phone").available()).isFalse();}
 @Test void aCompatibleApprovedConditionalQuestionCanSupplyAnIdentityButAnOpaqueLegacyIdCannot(){String text="How many years of React experience do you have?";when(q.getQuestionText()).thenReturn(text);when(q.getAnswerType()).thenReturn(AnswerType.NUMBER);when(authority.conditionalKey(text,AnswerType.NUMBER)).thenReturn(Optional.of("react_years"));assertThat(facts.identify(q).canonicalKey()).isEqualTo("experience_duration");when(q.getQuestionText()).thenReturn("name:cards[opaque][field0]");assertThat(facts.identify(q).requiresHumanConfirmation()).isTrue();}
}

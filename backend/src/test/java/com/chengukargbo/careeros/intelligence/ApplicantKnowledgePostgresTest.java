package com.chengukargbo.careeros.intelligence;
import static org.assertj.core.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
@SpringBootTest @Transactional
class ApplicantKnowledgePostgresTest {
 @Autowired ApplicantKnowledgeService service;
 @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
 @Test void originalsSurviveCorrectionsAndSkippedQuestionsNeverBecomeFacts(){
  var meaning=new ApplicantKnowledgeService.Meaning("approximately six years ago","on-and-off use",null,"intermittent",null,List.of("EDUCATION","PERSONAL_PROJECT"),List.of("Fixture project"),List.of(),"bootcamp",List.of());
  var first=service.save(new ApplicantKnowledgeService.Input("Fixture language",ApplicantKnowledgeService.Kind.SKILL,"I first learned during training and have used it intermittently.",meaning,ApplicantKnowledgeService.Disposition.APPROVED,null,null));
  var corrected=service.save(new ApplicantKnowledgeService.Input("Fixture language",ApplicantKnowledgeService.Kind.SKILL,"I first learned during training; most use was in personal projects.",meaning,ApplicantKnowledgeService.Disposition.APPROVED,first.id(),null));
  assertThat(service.history()).filteredOn(v->v.id().equals(first.id())).singleElement().satisfies(v->assertThat(v.originalLanguage()).isEqualTo(first.originalLanguage()));
  assertThat(service.approvedFor("Fixture language")).singleElement().satisfies(v->{assertThat(v.id()).isEqualTo(corrected.id());assertThat(v.meaning().professionalDuration()).isNull();});
  service.save(new ApplicantKnowledgeService.Input("Fixture motivation",ApplicantKnowledgeService.Kind.CAREER_STORY,"",null,ApplicantKnowledgeService.Disposition.SKIPPED,null,null));
  assertThat(service.approvedFor("Fixture motivation")).isEmpty();
 }
 @Test void anExplicitWithdrawalRetiresApprovalButAProposalDoesNot(){
  var first=service.save(new ApplicantKnowledgeService.Input("Fixture withdrawal",ApplicantKnowledgeService.Kind.SKILL,"An approved account",null,ApplicantKnowledgeService.Disposition.APPROVED,null,null));
  var proposal=service.save(new ApplicantKnowledgeService.Input("Fixture withdrawal",ApplicantKnowledgeService.Kind.SKILL,"An unconfirmed correction",null,ApplicantKnowledgeService.Disposition.PROPOSED,first.id(),null));
  assertThat(service.approvedFor("Fixture withdrawal")).singleElement().satisfies(v->assertThat(v.id()).isEqualTo(first.id()));
  service.save(new ApplicantKnowledgeService.Input("Fixture withdrawal",ApplicantKnowledgeService.Kind.SKILL,"",null,ApplicantKnowledgeService.Disposition.SKIPPED,proposal.id(),null));
  assertThat(service.approvedFor("Fixture withdrawal")).isEmpty();
 }

 @Test void retainingAnUnverifiedInferenceDoesNotVerifyItsDuration(){
  var experience=new ApplicantKnowledgeService.Experience(new java.math.BigDecimal("3"),"YEARS",true,ApplicantKnowledgeService.ExperienceContext.UNVERIFIED_RESUME_INFERENCE,null,"A résumé inference",null,null,"GLOBAL",null,null,null,null,null,null,null,null);
  var meaning=new ApplicantKnowledgeService.Meaning(null,null,null,null,null,List.of(),List.of(),List.of(),null,List.of(),experience);
  var value=service.save(new ApplicantKnowledgeService.Input("Fixture inference",ApplicantKnowledgeService.Kind.SKILL,"Retained as an unverified inference, not professional duration.",meaning,ApplicantKnowledgeService.Disposition.APPROVED,null,null));
  assertThat(value.meaning().experience().verificationStatus()).isEqualTo("UNVERIFIED");assertThat(value.meaning().experience().verifiedAt()).isNull();
 }

 @Test void unownedProfileCannotReadOrCorrectTheApplicantsTestimony(){
  // Production currently enforces a single local PRIMARY profile. Exercise the
  // repository owner boundary without weakening that database constraint.
  Long other=Long.MAX_VALUE;
  var profiles=org.mockito.Mockito.mock(com.chengukargbo.careeros.profile.ApplicantProfileRepository.class);var owner=org.mockito.Mockito.mock(com.chengukargbo.careeros.profile.ApplicantProfile.class);org.mockito.Mockito.when(owner.getId()).thenReturn(other);org.mockito.Mockito.when(profiles.findByProfileKey(com.chengukargbo.careeros.profile.ApplicantProfile.PRIMARY_PROFILE_KEY)).thenReturn(java.util.Optional.of(owner));
  var isolated=new ApplicantKnowledgeService(jdbc,profiles,new tools.jackson.databind.ObjectMapper());var value=service.save(new ApplicantKnowledgeService.Input("AWS",ApplicantKnowledgeService.Kind.SKILL,"I used AWS in my project.",new ApplicantKnowledgeService.Meaning(null,null,null,null,null,List.of("APPLICANT_TESTIMONY","GLOBAL","CONTEXT:PERSONAL_PROJECT"),List.of(),List.of(),null,List.of()),ApplicantKnowledgeService.Disposition.APPROVED,null,null));
  assertThat(isolated.history()).isEmpty();assertThat(isolated.approvedFor("AWS")).isEmpty();assertThatThrownBy(()->isolated.save(new ApplicantKnowledgeService.Input("AWS",ApplicantKnowledgeService.Kind.SKILL,"Not my fact",value.meaning(),ApplicantKnowledgeService.Disposition.APPROVED,value.id(),null))).isInstanceOf(com.chengukargbo.careeros.common.exception.BusinessValidationException.class);assertThat(service.approvedFor("AWS")).anyMatch(v->v.id().equals(value.id()));
 }

}

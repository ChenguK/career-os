package com.chengukargbo.careeros.intelligence;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.generation.*;
import com.chengukargbo.careeros.resume.StructuredResume;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

class WritingIntelligenceTest {
 private final ObjectMapper json=new ObjectMapper();
 @Test void resumeUsesSavedPacketAndFirstDraftWithoutRegeneration(){
  var ctx=mock(ApplicationGenerationContextService.class);var p=mock(WritingIntelligenceProvider.class);when(p.id()).thenReturn("TEST");when(p.model()).thenReturn("fixture");when(p.available()).thenReturn(true);
  var packet=new Request(Capability.COVER_LETTER_WRITER,"Cover Letter","DOCUMENT",List.of(new Evidence("skill","APPLICANT_SKILLS","Language")),List.of(),"Saved preference",null,List.of());var first=new Result("I use Language.","",List.of("skill"),List.of(new Claim("Language","skill","Language")),List.of(),false);
  var steps=mock(WritingIntelligenceStepService.class);var invocation=UUID.randomUUID();when(steps.pending(7L,Capability.COVER_LETTER_WRITER)).thenReturn(new WritingIntelligenceStepService.Saved(invocation,"TEST","fixture",packet,first,null,null));when(p.generate(any())).thenThrow(new Failure("INTELLIGENCE_RATE_LIMITED","Saved progress"));var service=spy(service(p,ctx));doReturn(packet).when(service).evidenceRequest(7L,"Cover Letter","DOCUMENT",Capability.COVER_LETTER_WRITER,null,null);service.setSteps(steps);
  assertThatThrownBy(()->service.coverLetter(7L,"Cover Letter",null)).isInstanceOf(Failure.class);verifyNoInteractions(ctx);verify(p).generate(argThat(r->r.capability()==Capability.WRITING_CRITIC&&r.priorDraft().equals(first.text())&&r.preferences().equals("Saved preference")));verify(steps).record(eq(7L),eq(invocation),eq("FIRST_CRITIC"),eq(p),any(),isNull(),eq("INTELLIGENCE_RATE_LIMITED"));
 }
 @Test void malformedSpanIsNotAnUnsupportedFact(){var packet=new Request(Capability.ANSWER_WRITER,"Skills","TEXT",List.of(new Evidence("s","APPLICANT_SKILLS","React")),List.of(),"",null,List.of());var result=new Result("I use React.","",List.of("s"),List.of(new Claim("Experience with React","s","React")),List.of(),false);var outcome=new WritingEvidenceVerifier().verify(packet,result);assertThat(outcome.claims().getFirst().status()).isEqualTo(WritingEvidenceVerifier.ClaimStatus.CLAIM_REFERENCE_INVALID);assertThat(outcome.findings()).noneMatch(v->v.startsWith("CLAIM_UNSUPPORTED"));}
 @Test void resumeAfterRevisionDoesNotCallProviderAgain(){var p=mock(WritingIntelligenceProvider.class);when(p.id()).thenReturn("TEST");when(p.model()).thenReturn("fixture");when(p.available()).thenReturn(true);var ctx=mock(ApplicationGenerationContextService.class);var packet=new Request(Capability.COVER_LETTER_WRITER,"Cover Letter","DOCUMENT",List.of(new Evidence("skill","APPLICANT_SKILLS","Language")),List.of(),"",null,List.of());var first=new Result("I use Language.","",List.of("skill"),List.of(new Claim("Language","skill","Language")),List.of(),false);var critic=new Result(first.text(),"",List.of(),List.of(),List.of("Improve clarity"),true);var steps=mock(WritingIntelligenceStepService.class);when(steps.pending(7L,Capability.COVER_LETTER_WRITER)).thenReturn(new WritingIntelligenceStepService.Saved(UUID.randomUUID(),"TEST","fixture",packet,first,critic,first));var s=spy(service(p,ctx));doReturn(packet).when(s).evidenceRequest(7L,"Cover Letter","DOCUMENT",Capability.COVER_LETTER_WRITER,null,null);s.setSteps(steps);assertThat(s.coverLetter(7L,"Cover Letter",null).automaticRevision()).isTrue();verify(p,never()).generate(any());verifyNoInteractions(ctx);}
 @Test void unavailableAdapterDoesNotSubstituteATemplate(){var p=new OpenAiWritingIntelligenceProvider("","",json);assertThat(p.available()).isFalse();assertThatThrownBy(()->p.generate(null)).isInstanceOf(Failure.class).hasMessageContaining("unavailable");}
 @Test void malformedProviderOutputIsRejected(){assertThatThrownBy(()->OpenAiWritingIntelligenceProvider.parse("{\"text\":\"invented\"}",json)).isInstanceOf(Failure.class).hasMessageContaining("invalid structured");}
 @Test void legacyAuthorshipIsNotPromotedByApproval(){assertThat(WritingStyleService.provenance("USER")).isEqualTo("LEGACY_UNKNOWN");assertThat(WritingStyleService.provenance("AI_GENERATED_USER_EDITED")).isEqualTo("AI_GENERATED_USER_EDITED");var s=new WritingStyleService.Source("REVISION",1L,7L,"Letter","text","AI_GENERATED",true,"UNDECIDED","TRADITIONAL",null);assertThat(s.eligible()).isFalse();}
 @Test void styleReferencesAreNotFactualEvidence(){var p=new Request(Capability.COVER_LETTER_WRITER,"Letter","DOCUMENT",List.of(),List.of(new Evidence("style1","USER_AUTHORED","Built reliable systems")),"",null,List.of());var r=new Result("Built reliable systems","",List.of(),List.of(new Claim("Built reliable systems","style1","Built reliable systems")),List.of(),false);assertThat(new WritingEvidenceVerifier().verify(p,r).passed()).isFalse();}
 @Test void exactCitationsAreRequiredAndProfessionalDurationIsSeparate(){var p=new Request(Capability.ANSWER_WRITER,"Experience?","TEXT",List.of(new Evidence("knowledge","APPLICANT_APPROVED_KNOWLEDGE","First learned six years ago; intermittent use")),List.of(),"",null,List.of());var r=new Result("6 years professional experience","",List.of("knowledge"),List.of(new Claim("6 years professional experience","knowledge","First learned six years ago")),List.of(),false);assertThat(new WritingEvidenceVerifier().verify(p,r).findings()).anyMatch(v->v.contains("Professional duration"));}
 @Test void knowledgePreservesDistinctDurationAndOriginalLanguage(){var meaning=new ApplicantKnowledgeService.Meaning("about six years ago","intermittent exposure",null,"on and off",null,List.of("EDUCATION","PERSONAL_PROJECT"),List.of(),List.of(),"training",List.of());var original="I learned during training and use it on and off.";var view=new ApplicantKnowledgeService.View(1L,"Language","SKILL",original,meaning,"APPROVED",null,7L,8L,"Years using language?","6","APPLICANT_SUPPLIED_FIELDS");assertThat(view.originalLanguage()).isEqualTo(original);assertThat(view.meaning().professionalDuration()).isNull();assertThat(view.sourceExecutableAnswer()).isEqualTo("6");}
 @Test void explicitFreshInvocationDoesNotResumeAnUnfinishedAttempt(){var ctx=mock(ApplicationGenerationContextService.class);when(ctx.build(7L,null,"Cover Letter")).thenThrow(new Failure("FIXTURE_CONTEXT","Fresh context required"));var p=mock(WritingIntelligenceProvider.class);var steps=mock(WritingIntelligenceStepService.class);var s=service(p,ctx);s.setSteps(steps);assertThatThrownBy(()->s.freshCoverLetter(7L,"Cover Letter",null)).hasMessageContaining("Fresh context required");verify(ctx).build(7L,null,"Cover Letter");verifyNoInteractions(steps);verify(p,never()).generate(any());}
 @Test void noAiPolicyStopsBeforeContextOrProvider(){var ctx=mock(ApplicationGenerationContextService.class);var p=mock(WritingIntelligenceProvider.class);var s=service(p,ctx);assertThatThrownBy(()->s.coverLetter(7L,"Write a cover letter without AI",null)).hasMessageContaining("personally authored");verifyNoInteractions(p,ctx);}
 @Test void unsupportedProviderIsUnavailable(){var ctx=mock(ApplicationGenerationContextService.class);var s=new WritingIntelligenceService(List.of(),"UNSUPPORTED",ctx,mock(ApplicantKnowledgeService.class),mock(WritingStyleService.class),new WritingEvidenceVerifier(),mock(JdbcTemplate.class),json);assertThat(s.available()).isFalse();}
 @Test void generationIsBoundedAndDoesNotChangeApplicationAnswers(){
  var ctx=mock(ApplicationGenerationContextService.class);var resume=new StructuredResume(null,null,List.of(new StructuredResume.Skill("Language",null,null)),List.of(),List.of(),List.of(),List.of());
  when(ctx.build(7L,null,"Cover Letter")).thenReturn(new ApplicationGenerationContext(7L,1L,null,3L,"digest",resume,List.of(),"jobdigest",new ApplicationGenerationContext.BoundedJobContext("Example","Engineer",List.of(),List.of(),List.of(),List.of()),"Concise",List.of(),"Cover Letter",true,true));
  var p=mock(WritingIntelligenceProvider.class);when(p.id()).thenReturn("TEST");when(p.model()).thenReturn("fixture");when(p.available()).thenReturn(true);
  var draft=new Result("I use Language.","Relevant skills",List.of("RESUME:3:SKILLS"),List.of(new Claim("Language","RESUME:3:SKILLS","Language")),List.of(),false);
  when(p.generate(any())).thenReturn(draft,new Result(draft.text(),"",List.of(),List.of(),List.of("Too generic"),true),draft,new Result(draft.text(),"",List.of(),List.of(),List.of(),false));
  var s=service(p,ctx);var value=s.coverLetter(7L,"Cover Letter",null);assertThat(value.automaticRevision()).isTrue();assertThat(value.firstDraft().text()).isEqualTo(draft.text());assertThat(value.evidencePacket().evidence()).noneMatch(e->e.kind().contains("CONTACT"));verify(p,times(3)).generate(any());
 }
 @Test void confirmedHardConstraintStopsBeforeContextOrProviderQuota(){
  var provider=mock(WritingIntelligenceProvider.class);var context=mock(ApplicationGenerationContextService.class);var authority=mock(com.chengukargbo.careeros.preparation.PreparationAuthorityService.class);
  doThrow(new com.chengukargbo.careeros.common.exception.BusinessValidationException("Remote-only conflict")).when(authority).requireEligible(7L);
  var service=service(provider,context);service.authority(authority);
  assertThatThrownBy(()->service.coverLetter(7L,"Cover Letter",null)).hasMessageContaining("Remote-only");verifyNoInteractions(context,provider);
 }
 @Test void clarifiedWritingResumesSavedFirstDraftWithoutGeneratingItAgain(){
  var p=mock(WritingIntelligenceProvider.class);when(p.id()).thenReturn("TEST");when(p.model()).thenReturn("fixture");when(p.available()).thenReturn(true);
  String text="I have 3 years of professional experience with JavaScript.";
  var evidence=List.of(new Evidence("duration","APPLICANT_PROFESSIONAL_DURATION",text));
  var request=new Request(Capability.ANSWER_WRITER,"Describe your professional experience with JavaScript","TEXT",evidence,List.of(),"Use the supplied facts",null,List.of());
  var first=new Result(text,"Preserved draft",List.of("duration"),List.of(new Claim(text,"duration",text)),List.of(),false);
  var steps=mock(WritingIntelligenceStepService.class);var invocation=UUID.randomUUID();when(steps.pendingAnswer(7L,request.question())).thenReturn(new WritingIntelligenceStepService.Saved(invocation,"TEST","fixture",request,first,null,null));
  when(p.generate(any())).thenReturn(first);var service=service(p,mock(ApplicationGenerationContextService.class));service.setSteps(steps);
  assertThat(service.clarifiedAnswer(7L,request.question(),"TEXT",evidence,"Use the supplied facts").text()).isEqualTo(text);
  verify(p,times(1)).generate(argThat(r->r.capability()==Capability.WRITING_CRITIC));
 }
 @Test void correctedStructuredFactsExcludeOldOriginalLanguageAndDuplicateTopicEvidence(){
  var ctx=mock(ApplicationGenerationContextService.class);var resume=new StructuredResume(null,null,List.of(new StructuredResume.Skill("JavaScript",null,null)),List.of(),List.of(),List.of(),List.of());
  String question="Describe your professional experience with JavaScript";
  when(ctx.build(7L,null,question)).thenReturn(new ApplicationGenerationContext(7L,1L,null,3L,"digest",resume,List.of(),"jobdigest",new ApplicationGenerationContext.BoundedJobContext("Fixture","Engineer",List.of("JavaScript"),List.of(),List.of(),List.of()),"Concise",List.of(),"",true,true));
  var provider=mock(WritingIntelligenceProvider.class);var service=service(provider,ctx);
  var knowledge=(ApplicantKnowledgeService)org.springframework.test.util.ReflectionTestUtils.getField(service,"knowledge");
  var experience=new ApplicantKnowledgeService.Experience(new java.math.BigDecimal("5"),"YEARS",true,ApplicantKnowledgeService.ExperienceContext.PAID_FREELANCE_CONTRACT,"Client","Built a website.",null,null,"GLOBAL",null,"APPLICANT_SUPPLIED_FIELDS","APPLICANT_CONFIRMED","2026-10-31T00:00:00Z",7L,"javascript","fingerprint",null);
  var meaning=new ApplicantKnowledgeService.Meaning(null,null,null,null,null,List.of(),List.of(),List.of(),null,List.of(),experience);
  var view=new ApplicantKnowledgeService.View(22L,"javascript","SKILL","Previously stated 3 years; preserved original language.",meaning,"APPROVED",21L,null,null,null,null,"APPLICANT_SUPPLIED_FIELDS");
  when(knowledge.approvedFor(anyString())).thenReturn(List.of(view));
  var packet=service.evidenceRequest(7L,question,"TEXT",Capability.ANSWER_WRITER,null,null);
  assertThat(packet.evidence()).anyMatch(e->e.kind().equals("APPLICANT_PROFESSIONAL_DURATION")&&e.text().contains("5 years"));
  assertThat(packet.evidence()).noneMatch(e->e.text().contains("3 years"));
  assertThat(packet.evidence().stream().map(Evidence::id).toList()).doesNotHaveDuplicates();verifyNoInteractions(provider);
 }

 @Test void personalDurationCannotBeReclassifiedAsProfessionalEvenWhenBothNumbersAppearInEvidence(){
  var evidence=List.of(new Evidence("professional","APPLICANT_PROFESSIONAL_DURATION","I have 0 years of professional experience with React."),new Evidence("project","APPLICANT_PROJECT","I have 3 years of personal React project experience."));
  String text="I have 0 years of professional experience with React. I have 3 years of professional React experience.";
  var packet=new Request(Capability.ANSWER_WRITER,"Describe React experience","TEXT",evidence,List.of(),"",null,List.of());
  var draft=new Result(text,"",List.of("professional"),List.of(new Claim(evidence.getFirst().text(),"professional",evidence.getFirst().text())),List.of(),false);
  assertThat(new WritingEvidenceVerifier().verify(packet,draft).findings()).anyMatch(f->f.contains("differs from"));
 }
 @Test void authorizedCoverLetterContextIncludesPersonalProjectsWithoutInventingProfessionalDuration(){
  var ctx=mock(ApplicationGenerationContextService.class);var project=new StructuredResume.Project("DevCommands API","A personal React project.",null,null,List.of("React"),List.of(),new StructuredResume.Provenance(1,2,"Personal Projects"));
  var resume=new StructuredResume(null,null,List.of(),List.of(),List.of(),List.of(project),List.of());
  when(ctx.build(7L,null,"Cover Letter")).thenReturn(new ApplicationGenerationContext(7L,1L,null,3L,"digest",resume,List.of(),"jobdigest",new ApplicationGenerationContext.BoundedJobContext("Fixture","Engineer",List.of("React"),List.of(),List.of(),List.of()),"Concise",List.of(),"",true,true));
  var packet=service(mock(WritingIntelligenceProvider.class),ctx).evidenceRequest(7L,"Cover Letter","DOCUMENT",Capability.COVER_LETTER_WRITER,null,null);
  assertThat(packet.evidence()).anyMatch(e->e.kind().equals("APPLICANT_PROJECT")&&e.text().contains("personal React project"));
  assertThat(packet.evidence()).noneMatch(e->e.kind().equals("APPLICANT_PROFESSIONAL_DURATION"));
 }
 @Test void answerCriticRateLimitResumesSavedDraftOnlyAfterExplicitRetry(){
  var p=mock(WritingIntelligenceProvider.class);when(p.id()).thenReturn("TEST");when(p.model()).thenReturn("fixture");when(p.available()).thenReturn(true);
  var evidence=List.of(new Evidence("duration","APPLICANT_PROFESSIONAL_DURATION","0 years of professional experience with Azure/AWS."));var request=new Request(Capability.ANSWER_WRITER,"Azure/AWS experience?","TEXT",evidence,List.of(),"Concise",null,List.of());var first=new Result(evidence.getFirst().text(),"Specific duration",List.of("duration"),List.of(new Claim(evidence.getFirst().text(),"duration",evidence.getFirst().text())),List.of(),false);
  var steps=mock(WritingIntelligenceStepService.class);var invocation=UUID.randomUUID();when(steps.pendingAnswer(7L,request.question())).thenReturn(new WritingIntelligenceStepService.Saved(invocation,"TEST","fixture",request,first,null,null));when(p.generate(any())).thenThrow(new Failure("INTELLIGENCE_RATE_LIMITED","fixture")).thenReturn(first);
  var service=service(p,mock(ApplicationGenerationContextService.class));service.setSteps(steps);
  assertThatThrownBy(()->service.clarifiedAnswer(7L,request.question(),"TEXT",evidence,"Concise")).isInstanceOfSatisfying(Failure.class,f->assertThat(f.code()).isEqualTo("INTELLIGENCE_RATE_LIMITED"));verify(p,times(1)).generate(any());
  assertThat(service.clarifiedAnswer(7L,request.question(),"TEXT",evidence,"Concise").text()).isEqualTo(first.text());verify(p,times(2)).generate(argThat(r->r.capability()==Capability.WRITING_CRITIC&&r.priorDraft().equals(first.text())));verify(p,never()).generate(argThat(r->r.capability()==Capability.ANSWER_WRITER));
 }
 private WritingIntelligenceService service(WritingIntelligenceProvider p,ApplicationGenerationContextService ctx){var k=mock(ApplicantKnowledgeService.class);var styles=mock(WritingStyleService.class);when(styles.selected(null)).thenReturn(List.of());var jdbc=mock(JdbcTemplate.class);return new WritingIntelligenceService(List.of(p),"TEST",ctx,k,styles,new WritingEvidenceVerifier(),jdbc,json);}
}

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
 @Test void unavailableAdapterDoesNotSubstituteATemplate(){var p=new OpenAiWritingIntelligenceProvider("","",json);assertThat(p.available()).isFalse();assertThatThrownBy(()->p.generate(null)).isInstanceOf(Failure.class).hasMessageContaining("unavailable");}
 @Test void malformedProviderOutputIsRejected(){assertThatThrownBy(()->OpenAiWritingIntelligenceProvider.parse("{\"text\":\"invented\"}",json)).isInstanceOf(Failure.class).hasMessageContaining("invalid structured");}
 @Test void legacyAuthorshipIsNotPromotedByApproval(){assertThat(WritingStyleService.provenance("USER")).isEqualTo("LEGACY_UNKNOWN");assertThat(WritingStyleService.provenance("AI_GENERATED_USER_EDITED")).isEqualTo("AI_GENERATED_USER_EDITED");var s=new WritingStyleService.Source("REVISION",1L,7L,"Letter","text","AI_GENERATED",true,"UNDECIDED","TRADITIONAL",null);assertThat(s.eligible()).isFalse();}
 @Test void styleReferencesAreNotFactualEvidence(){var p=new Request(Capability.COVER_LETTER_WRITER,"Letter","DOCUMENT",List.of(),List.of(new Evidence("style1","USER_AUTHORED","Built reliable systems")),"",null,List.of());var r=new Result("Built reliable systems","",List.of(),List.of(new Claim("Built reliable systems","style1","Built reliable systems")),List.of(),false);assertThat(new WritingEvidenceVerifier().verify(p,r).passed()).isFalse();}
 @Test void exactCitationsAreRequiredAndProfessionalDurationIsSeparate(){var p=new Request(Capability.ANSWER_WRITER,"Experience?","TEXT",List.of(new Evidence("knowledge","APPLICANT_APPROVED_KNOWLEDGE","First learned six years ago; intermittent use")),List.of(),"",null,List.of());var r=new Result("6 years professional experience","",List.of("knowledge"),List.of(new Claim("6 years professional experience","knowledge","First learned six years ago")),List.of(),false);assertThat(new WritingEvidenceVerifier().verify(p,r).findings()).anyMatch(v->v.contains("Professional duration"));}
 @Test void knowledgePreservesDistinctDurationAndOriginalLanguage(){var meaning=new ApplicantKnowledgeService.Meaning("about six years ago","intermittent exposure",null,"on and off",null,List.of("EDUCATION","PERSONAL_PROJECT"),List.of(),List.of(),"training",List.of());var original="I learned during training and use it on and off.";var view=new ApplicantKnowledgeService.View(1L,"Language","SKILL",original,meaning,"APPROVED",null,7L,8L,"Years using language?","6","APPLICANT_SUPPLIED_FIELDS");assertThat(view.originalLanguage()).isEqualTo(original);assertThat(view.meaning().professionalDuration()).isNull();assertThat(view.sourceExecutableAnswer()).isEqualTo("6");}
 @Test void noAiPolicyStopsBeforeContextOrProvider(){var ctx=mock(ApplicationGenerationContextService.class);var p=mock(WritingIntelligenceProvider.class);var s=service(p,ctx);assertThatThrownBy(()->s.coverLetter(7L,"Write a cover letter without AI",null)).hasMessageContaining("personally authored");verifyNoInteractions(p,ctx);}
 @Test void unsupportedProviderIsUnavailable(){var ctx=mock(ApplicationGenerationContextService.class);var s=new WritingIntelligenceService(List.of(),"UNSUPPORTED",ctx,mock(ApplicantKnowledgeService.class),mock(WritingStyleService.class),new WritingEvidenceVerifier(),mock(JdbcTemplate.class),json);assertThat(s.available()).isFalse();}
 @Test void generationIsBoundedAndDoesNotChangeApplicationAnswers(){
  var ctx=mock(ApplicationGenerationContextService.class);var resume=new StructuredResume(null,null,List.of(new StructuredResume.Skill("Language",null,null)),List.of(),List.of(),List.of(),List.of());
  when(ctx.build(7L,null,"Cover Letter")).thenReturn(new ApplicationGenerationContext(7L,1L,null,3L,"digest",resume,List.of(),"jobdigest",new ApplicationGenerationContext.BoundedJobContext("Example","Engineer",List.of(),List.of(),List.of(),List.of()),"Concise",List.of(),"Cover Letter",true,true));
  var p=mock(WritingIntelligenceProvider.class);when(p.id()).thenReturn("TEST");when(p.model()).thenReturn("fixture");when(p.available()).thenReturn(true);
  var draft=new Result("I use Language.","Relevant skills",List.of("RESUME:3:SKILLS"),List.of(new Claim("Language","RESUME:3:SKILLS","Language")),List.of(),false);
  when(p.generate(any())).thenReturn(draft,new Result(draft.text(),"",List.of(),List.of(),List.of("Too generic"),true),draft,new Result(draft.text(),"",List.of(),List.of(),List.of(),false));
  var s=service(p,ctx);var value=s.coverLetter(7L,"Cover Letter",null);assertThat(value.automaticRevision()).isTrue();assertThat(value.firstDraft().text()).isEqualTo(draft.text());assertThat(value.evidencePacket().evidence()).noneMatch(e->e.kind().contains("CONTACT"));verify(p,times(4)).generate(any());
 }
 private WritingIntelligenceService service(WritingIntelligenceProvider p,ApplicationGenerationContextService ctx){var k=mock(ApplicantKnowledgeService.class);var styles=mock(WritingStyleService.class);when(styles.selected(null)).thenReturn(List.of());var jdbc=mock(JdbcTemplate.class);return new WritingIntelligenceService(List.of(p),"TEST",ctx,k,styles,new WritingEvidenceVerifier(),jdbc,json);}
}

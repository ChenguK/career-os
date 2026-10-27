package com.chengukargbo.careeros.writing;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;
import com.chengukargbo.careeros.intelligence.WritingIntelligenceService;
import com.chengukargbo.careeros.intelligence.WritingEvidenceVerifier;
class DelegatedWritingValidationTest {
 Request request(){return new Request(Capability.COVER_LETTER_WRITER,"Cover letter","DOCUMENT",List.of(new Evidence("RESUME:1:SUMMARY","APPLICANT_SUMMARY","I develop accessible web applications."),new Evidence("JOB:1","AUTHORITATIVE_JOB_CONTEXT","Verified fixture job")),List.of(),"",null,List.of());}
 WritingIntelligenceService.Draft draft(String text){var result=new Result(text,"SUPPORTED",List.of("RESUME:1:SUMMARY"),List.of(new Claim("I develop accessible web applications.","RESUME:1:SUMMARY","I develop accessible web applications.")),List.of(),false);return new WritingIntelligenceService.Draft(1L,text,"FIXTURE","fixture",request(),result,result,null,new WritingEvidenceVerifier().verify(request(),result),false,true,"AI_ALLOWED",List.of());}
 @Test void completeSupportedSentencesMayPass(){assertThatCode(()->DelegatedWritingValidation.requireSupported(draft("Dear Hiring Manager,\n\nI develop accessible web applications.\n\nBest,\nFixture Applicant"),request(),"Fixture Applicant")).doesNotThrowAnyException();}
 @Test void omittedPersonalClaimCannotPassBecauseAnotherCitationMatches(){assertThatThrownBy(()->DelegatedWritingValidation.requireSupported(draft("I develop accessible web applications. I have ten years of professional experience."),request(),"Fixture Applicant")).hasMessageContaining("without complete verified support");}
 @Test void connectingAssertionCannotBorrowAValidFragment(){assertThatThrownBy(()->DelegatedWritingValidation.requireSupported(draft("I am an expert because I develop accessible web applications."),request(),"Fixture Applicant")).hasMessageContaining("without complete verified support");}
 @Test void approvalAndAskBeforeInstructionsAreConservativeReviewStops(){assertThat(DelegatedWritingValidation.requiresPersonalReview("Do not use generated text without my approval.")).isTrue();assertThat(DelegatedWritingValidation.requiresPersonalReview("Ask before generating a letter.")).isTrue();assertThat(DelegatedWritingValidation.requiresPersonalReview("Concise and factual.")).isFalse();}
 @Test void requestedPersonalReviewRemainsRequired(){var original=request();var current=new Request(original.capability(),original.question(),original.controlType(),original.evidence(),List.of(),"I want to personally review every cover letter",null,List.of());var d=draft("I develop accessible web applications.");var withPreference=new WritingIntelligenceService.Draft(d.runId(),d.text(),d.provider(),d.model(),current,d.firstDraft(),d.critic(),d.revision(),d.factuality(),false,true,d.policy(),List.of());assertThatThrownBy(()->DelegatedWritingValidation.requireSupported(withPreference,current,"Fixture Applicant")).hasMessageContaining("personal review");}
}

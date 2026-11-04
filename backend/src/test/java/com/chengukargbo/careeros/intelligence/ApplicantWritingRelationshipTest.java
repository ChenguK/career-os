package com.chengukargbo.careeros.intelligence;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.generation.ApplicationGenerationContextService;

/** Scripted model responses exercise the real bounded writer/critic orchestration; no inference. */
class ApplicantWritingRelationshipTest {
 final String duration="0 years of professional experience with Azure/AWS.";
 final String question="Please indicate approximately how many years of professional experience with Azure/AWS";
 final String deployment="Built and deployed a video discovery application with API-driven search and embedded playback.";
 final String apis="Built RESTful endpoints with Node.js and Express and integrated external services in a personal project.";
 final ObjectMapper json=new ObjectMapper();
 List<Evidence> evidence(String provider){return List.of(
  new Evidence("CLARIFIED:DURATION","APPLICANT_PROFESSIONAL_DURATION",duration),
  new Evidence("question","EMPLOYER_QUESTION",question,null,new AnswerField("textarea",null,null,2000,null,null,"AI_POLICY_UNKNOWN")),
  new Evidence("deployment","APPLICANT_PROJECT",deployment,new EvidenceSource("Video discovery","PROJECT_PAYMENT_UNVERIFIED",List.of("React"),provider+":fixture","c".repeat(64),"PROJECTS",1,3)),
  new Evidence("api","APPLICANT_PROJECT",apis,new EvidenceSource("API project","PERSONAL_PROJECT",List.of("Node.js","Express"),provider+":fixture","d".repeat(64),"PERSONAL PROJECTS",4,6)),
  new Evidence("job","AUTHORITATIVE_JOB_CONTEXT","The employer requests cloud infrastructure experience and Azure deployments."));}
 WritingIntelligenceProvider provider(){var p=mock(WritingIntelligenceProvider.class);when(p.id()).thenReturn("TEST");when(p.model()).thenReturn("fixture");when(p.available()).thenReturn(true);return p;}
 WritingIntelligenceService service(WritingIntelligenceProvider p){return new WritingIntelligenceService(List.of(p),"TEST",mock(ApplicationGenerationContextService.class),mock(ApplicantKnowledgeService.class),mock(WritingStyleService.class),new WritingEvidenceVerifier(),mock(JdbcTemplate.class),json);}
 Result result(String text,List<Claim> claims,boolean grounded,List<String> findings,String assessment,List<String> context){return new Result(text,"Controlled model fixture",claims.stream().map(Claim::evidenceId).distinct().toList(),claims,findings,!grounded,null,new QualityReview(grounded,true,"",true,assessment,context));}
 Claim fact(){return new Claim(duration,"CLARIFIED:DURATION",duration);}
 WritingIntelligenceService.Draft write(WritingIntelligenceProvider p,List<Evidence> evidence,AnswerStyle style){return service(p).styledClarifiedAnswer(7L,question,"TEXT",evidence,ApplicantWritingContext.VERSION+style.instructions(),false,false,null);}

 @ParameterizedTest @ValueSource(strings={"LEVER","ASHBY","GREENHOUSE","GENERIC_HTML","FUTURE_PROVIDER"})
 void speculativeBridgeReceivesOneTargetedCorrectionWhileDeploymentRemainsSupported(String providerName){
  String original="I have 0 years of professional experience with Azure/AWS. I have deployed web applications, such as the video discovery app in my NEW FAVORITE VIDEO project, giving me transferable experience for cloud environments.";
  String bridge="giving me transferable experience for cloud environments";
  var claims=List.of(fact(),new Claim("deployed web applications","deployment",deployment),new Claim(bridge,"deployment",deployment));
  var first=result(original,claims,true,List.of(),"INCLUDED",List.of("deployment"));
  var critique=result(original,claims,false,List.of("Unsupported relationship: \""+bridge+"\". Building and deploying the video discovery application is documented, but relevance to cloud environments is not established."),"INCLUDED",List.of("deployment"));
  String revised="I have 0 years of professional experience with Azure/AWS. My projects include a deployed video discovery application and RESTful endpoints built with Node.js and Express.";
  var corrected=result(revised,List.of(fact(),new Claim("a deployed video discovery application","deployment",deployment),new Claim("RESTful endpoints built with Node.js and Express","api",apis)),true,List.of(),"INCLUDED",List.of("deployment","api"));
  var p=provider();when(p.generate(any())).thenReturn(first,critique,corrected,corrected);
  var draft=write(p,evidence(providerName),AnswerStyle.PROFESSIONAL);
  assertThat(draft.recommended()).isTrue();assertThat(draft.automaticRevision()).isTrue();assertThat(draft.text()).contains("0 years","deployed video discovery application","RESTful endpoints","Node.js","Express").doesNotContain("transferable experience for cloud","on Azure");
  assertThat(draft.firstDraft().text()).contains(bridge);assertThat(draft.critic().quality().complete()).isTrue();assertThat(draft.critic().quality().grounded()).isFalse();
  var requests=ArgumentCaptor.forClass(Request.class);verify(p,times(4)).generate(requests.capture());var calls=requests.getAllValues();assertThat(calls.get(1).revisionInstructions()).contains(ApplicantWritingContext.RELATIONSHIP_REVIEW);
  assertThat(calls.get(2).revisionInstructions()).anyMatch(v->v.contains(bridge)).contains(ApplicantWritingContext.RELATIONSHIP_REPAIR).noneMatch(v->v.startsWith("STYLE_INCOMPLETE"));
  assertThat(ApplicantWritingContext.from(calls.get(2)).writingGoal().draftToReviseOrVerify()).contains(bridge);
  assertThat(calls.get(3).priorDraft()).contains("deployed video discovery application");assertThat(calls.get(3).revisionInstructions()).contains(ApplicantWritingContext.RELATIONSHIP_REVIEW);
 }
 @Test void documentedDeploymentIsNotRejectedBecauseTheQuestionNamesAnUnsupportedPlatform(){
  String text="I have 0 years of professional experience with Azure/AWS. I built and deployed a video discovery application.";
  var supported=result(text,List.of(fact(),new Claim("built and deployed a video discovery application","deployment",deployment)),true,List.of(),"INCLUDED",List.of("deployment"));
  var p=provider();when(p.generate(any())).thenReturn(supported);var draft=write(p,evidence("fixture"),AnswerStyle.PROFESSIONAL);assertThat(draft.recommended()).isTrue();assertThat(draft.automaticRevision()).isFalse();assertThat(draft.text()).contains("0 years","built and deployed");verify(p,times(2)).generate(any());
 }
 @Test void aSupportedTransferableSkillIsAllowedWithoutAWordBlacklist(){
  String source="Designed RESTful endpoints with input validation and consistent HTTP error responses in a personal Node.js project.";
  String text="I have 0 years of professional experience with Azure/AWS. My request validation and HTTP error-handling skills from building RESTful endpoints are transferable to HTTP API design.";
  var evidence=new ArrayList<>(evidence("fixture"));evidence.set(3,new Evidence("api","APPLICANT_PROJECT",source));
  var supported=result(text,List.of(fact(),new Claim("request validation and HTTP error-handling skills from building RESTful endpoints are transferable to HTTP API design","api",source)),true,List.of(),"INCLUDED",List.of("api"));
  var p=provider();when(p.generate(any())).thenReturn(supported);var draft=write(p,evidence,AnswerStyle.PROFESSIONAL);assertThat(draft.recommended()).isTrue();assertThat(draft.text()).contains("transferable to HTTP API design").doesNotContain("transferable to Azure");verify(p,times(2)).generate(any());
 }
 @Test void genericDeploymentDoesNotEstablishANamedPlatform(){
  String bad="I have 0 years of professional experience with Azure/AWS. I deployed a video discovery application on Azure.";
  var first=result(bad,List.of(fact(),new Claim("deployed a video discovery application on Azure","deployment",deployment)),true,List.of(),"INCLUDED",List.of("deployment"));
  var rejected=result(bad,first.claims(),false,List.of("Unsupported span \"on Azure\": the project source documents deployment, not its hosting platform. The job requirement is not applicant evidence."),"INCLUDED",List.of("deployment"));
  String good="I have 0 years of professional experience with Azure/AWS. I built and deployed a video discovery application with API-driven search.";
  var fixed=result(good,List.of(fact(),new Claim("built and deployed a video discovery application with API-driven search","deployment",deployment)),true,List.of(),"INCLUDED",List.of("deployment"));
  var p=provider();when(p.generate(any())).thenReturn(first,rejected,fixed,fixed);var draft=write(p,evidence("fixture"),AnswerStyle.PROFESSIONAL);assertThat(draft.recommended()).isTrue();assertThat(draft.text()).contains("API-driven search").doesNotContain("on Azure");verify(p,times(4)).generate(any());
 }
 @ParameterizedTest @ValueSource(strings={"PROFESSIONAL","CONCISE"})
 void zeroWithAdjacentProjectsKeepsConcreteContextInsteadOfAnInventedQualification(String style){
  String text="I have 0 years of professional experience with Azure/AWS. My personal project included RESTful endpoints with Node.js and Express.";
  var supported=result(text,List.of(fact(),new Claim("RESTful endpoints with Node.js and Express","api",apis)),true,List.of(),"INCLUDED",List.of("api"));var p=provider();when(p.generate(any())).thenReturn(supported);var draft=write(p,evidence("fixture"),AnswerStyle.valueOf(style));assertThat(draft.recommended()).isTrue();assertThat(draft.text()).contains("0 years","personal project","RESTful endpoints");verify(p,times(2)).generate(any());
 }
 @ParameterizedTest @ValueSource(strings={"PROFESSIONAL","CONCISE","FACTUAL"})
 void noAdjacentEvidenceDoesNotRequireInventingContext(String style){
  var supported=new Result(duration,"Only the documented fact",List.of("CLARIFIED:DURATION"),List.of(fact()),List.of(),false,null,new QualityReview(true,true,"Only the confirmed duration was supplied; no project contributions or employment responsibilities are available to add.",true,"NO_SUITABLE_CONTEXT",List.of()));
  var p=provider();when(p.generate(any())).thenReturn(supported);var draft=write(p,List.of(evidence("fixture").getFirst()),AnswerStyle.valueOf(style));assertThat(draft.recommended()).isTrue();assertThat(draft.automaticRevision()).isFalse();assertThat(draft.text()).contains("0 years").doesNotContain("project","transferable");verify(p,times(2)).generate(any());
 }
 @Test void documentedDirectExperienceDoesNotGetDowngradedToAdjacentExperience(){
  String direct="3 years of professional experience with Azure";String source="Maintained Azure App Service deployments and monitored application health in paid employment.";
  String text="I have 3 years of professional experience with Azure, maintaining App Service deployments and monitoring application health.";
  var evidence=List.of(new Evidence("CLARIFIED:DURATION","APPLICANT_PROFESSIONAL_DURATION",direct),new Evidence("work","APPLICANT_EMPLOYMENT",source));
  var supported=result(text,List.of(new Claim("3 years of professional experience with Azure","CLARIFIED:DURATION",direct),new Claim("maintaining App Service deployments and monitoring application health","work",source)),true,List.of(),"INCLUDED",List.of("work"));var p=provider();when(p.generate(any())).thenReturn(supported);var draft=write(p,evidence,AnswerStyle.PROFESSIONAL);assertThat(draft.recommended()).isTrue();assertThat(draft.text()).contains("3 years","Azure","App Service").doesNotContain("merely","transferable");verify(p,times(2)).generate(any());
 }
 @Test void anExhaustedRevisionNeverStartsAnotherWriterSequence(){
  String bad=duration+" My web deployment establishes cloud infrastructure expertise.";var rejected=result(bad,List.of(fact(),new Claim("cloud infrastructure expertise","deployment",deployment)),false,List.of("Unsupported relationship: web deployment does not establish cloud infrastructure expertise."),"INCLUDED",List.of("deployment"));
  var p=provider();when(p.generate(any())).thenReturn(rejected);var draft=write(p,evidence("fixture"),AnswerStyle.PROFESSIONAL);assertThat(draft.recommended()).isFalse();assertThat(draft.factuality().passed()).isFalse();verify(p,times(4)).generate(any());
 }
}

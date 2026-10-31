package com.chengukargbo.careeros.intelligence;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;
class GrokWritingIntelligenceProviderTest {
 final ObjectMapper json=new ObjectMapper();
 Request request(){return new Request(Capability.ANSWER_WRITER,"Describe JavaScript experience","TEXT",List.of(new Evidence("fact","APPLICANT_PROFESSIONAL_DURATION","3 years")),List.of(),"Do not invent experience",null,List.of());}
 String wire(String model,String reason,String content){return json.writeValueAsString(Map.of("model",model,"choices",List.of(Map.of("finish_reason",reason,"message",Map.of("content",content)))));}
 @Test void configuredGrokUsesExistingGeneralizedContract(){var result=new Result("3 years","Exact supplied duration",List.of("fact"),List.of(new Claim("3 years","fact","3 years")),List.of(),false);var provider=new GrokWritingIntelligenceProvider("fixture-secret","grok-controlled",json,request->{assertThat(request.uri().toString()).isEqualTo("https://api.x.ai/v1/chat/completions");assertThat(request.timeout().orElseThrow().toSeconds()).isEqualTo(45);return new GrokWritingIntelligenceProvider.Reply(200,wire("grok-controlled","stop",json.writeValueAsString(result)));});assertThat(provider.id()).isEqualTo("GROK");assertThat(provider.generate(request()).text()).isEqualTo("3 years");}
 @Test void noCredentialMeansNoRequest(){var calls=new AtomicInteger();var provider=new GrokWritingIntelligenceProvider("","",json,r->{calls.incrementAndGet();return null;});assertThatThrownBy(()->provider.generate(request())).isInstanceOf(Failure.class);assertThat(calls.get()).isZero();}
 @Test void errorsDoNotLeakSecretsOrRetry(){for(int status:List.of(400,401,403,404,429,500)){var calls=new AtomicInteger();var provider=new GrokWritingIntelligenceProvider("fixture-secret","grok-controlled",json,r->{calls.incrementAndGet();return new GrokWritingIntelligenceProvider.Reply(status,"untrusted response fixture-secret");});assertThatThrownBy(()->provider.generate(request())).isInstanceOf(Failure.class).hasMessageNotContaining("fixture-secret").hasMessageNotContaining("untrusted");assertThat(calls.get()).isEqualTo(1);}}
 @Test void rejectsUnfinishedMalformedAndSwitchedModel(){for(String response:List.of("invalid",wire("another-model","stop","{}"),wire("grok-controlled","length","{}"),wire("grok-controlled","stop","{}"))){var provider=new GrokWritingIntelligenceProvider("fixture-secret","grok-controlled",json,r->new GrokWritingIntelligenceProvider.Reply(200,response));assertThatThrownBy(()->provider.generate(request())).isInstanceOf(Failure.class);}}
 @Test void timeoutAndUnsupportedCapabilityDoNotRetry(){var calls=new AtomicInteger();var provider=new GrokWritingIntelligenceProvider("fixture-secret","grok-controlled",json,r->{calls.incrementAndGet();throw new HttpTimeoutException("private message");});assertThatThrownBy(()->provider.generate(request())).hasMessageContaining("timed out").hasMessageNotContaining("private message");assertThat(calls.get()).isEqualTo(1);assertThatThrownBy(()->provider.generate(new Request(Capability.SEMANTIC_WRITING_IMPROVEMENTS,"Question","TEXT",List.of(),List.of(),null,null,List.of()))).hasMessageContaining("does not support");assertThat(calls.get()).isEqualTo(1);}
}

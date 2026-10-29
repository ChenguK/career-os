package com.chengukargbo.careeros.generation;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.net.*;
import java.util.*;
import tools.jackson.databind.ObjectMapper;
class HostedJobPostingSourceTest {
 private final PublicPostingHttp http=mock(PublicPostingHttp.class);private final ObjectMapper json=new ObjectMapper();
 private final String id="54c461be-4792-41f2-ad95-d88d0193f393";
 @Test void leverBindsIdentityPreservesSectionsAndDoesNotInventMissingMetadata()throws Exception{
  String url="https://jobs.lever.co/example/"+id;
  when(http.get(URI.create("https://api.lever.co/v0/postings/example/"+id))).thenReturn(json.writeValueAsString(Map.of("id",id,"hostedUrl",url,"applyUrl",url+"/apply","text","Engineer","descriptionPlain","Verified responsibilities and requirements. ".repeat(5),"lists",List.of(Map.of("text","Preferred qualifications","content","<li>Optional knowledge</li>")))));
  when(http.get(URI.create(url))).thenReturn("<title>Example &amp; Co - Engineer</title>");
  var p=new HostedJobPostingSource(http,json).discover(URI.create(url+"/apply?tracking=x"));
  assertThat(p.details().company()).isEqualTo("Example & Co");assertThat(p.details().arrangement()).isEqualTo(com.chengukargbo.careeros.jobs.RemoteType.UNKNOWN);assertThat(p.details().salaryMin()).isNull();assertThat(p.details().currency()).isNull();assertThat(p.text()).contains("Preferred qualifications","Optional knowledge");assertThat(p.sourceUrl()).startsWith("https://api.lever.co/");
 }
 @Test void greenhouseUsesExactIdAndStructuredCentsAndDecodesDescription()throws Exception{
  when(http.get(any())).thenReturn("{\"id\":123,\"title\":\"Engineer\",\"company_name\":\"Example\",\"content\":\"&lt;p&gt;"+"Verified responsibilities and requirements. ".repeat(5)+"&lt;/p&gt;\",\"pay_input_ranges\":[{\"min_cents\":10000000,\"max_cents\":15000000,\"currency_type\":\"USD\"}]}");
  var p=new HostedJobPostingSource(http,json).retrieve(URI.create("https://boards.greenhouse.io/example/jobs/123"));assertThat(p.details().salaryMin()).isEqualByComparingTo("100000");assertThat(p.text()).doesNotContain("<p>","&lt;");
  assertThatThrownBy(()->new HostedJobPostingSource(http,json).retrieve(URI.create("https://boards.greenhouse.io/example/jobs/124"))).hasMessageContaining("could not verify");
 }
 @Test void postingAndApplicationAliasesHaveOneIdentity(){for(String provider:List.of("ashby","lever")){String root="https://"+(provider.equals("ashby")?"jobs.ashbyhq.com":"jobs.lever.co")+"/example/"+id;assertThat(HostedPostingIdentity.from(URI.create(root)).orElseThrow().key()).isEqualTo(HostedPostingIdentity.from(URI.create(root+(provider.equals("ashby")?"/application":"/apply")+"?utm_source=x")).orElseThrow().key());}assertThat(HostedPostingIdentity.from(URI.create("https://boards.greenhouse.io/example/jobs/123"))).isEqualTo(HostedPostingIdentity.from(URI.create("https://job-boards.greenhouse.io/example/jobs/123/")));}
 @ParameterizedTest @ValueSource(strings={"http://jobs.lever.co/example/123","https://user:pass@jobs.lever.co/example/123","https://jobs.lever.co.evil.test/example/123","https://jobs.lever.co:8080/example/123","https://127.0.0.1/example/123","file:///etc/passwd"})void unsafeOrUnverifiedIdentityHasNoAdapter(String value){assertThat(HostedPostingIdentity.from(URI.create(value))).isEmpty();}
 @ParameterizedTest @ValueSource(strings={"127.0.0.1","10.0.0.1","169.254.169.254","100.64.0.1","::1","fc00::1","fe80::1","224.0.0.1"})void refusesNonPublicResolution(String address)throws Exception{assertThat(PublicPostingHttp.publicAddress(InetAddress.getByName(address))).isFalse();}
 @Test void transportRejectsForeignHostsCredentialsAndLocalRedirectTargets(){for(String value:List.of("https://localhost/","https://api.lever.co:8080/","https://user@api.lever.co/","http://api.lever.co/","https://169.254.169.254/","https://api.lever.co.evil.test/"))assertThatThrownBy(()->PublicPostingHttp.validate(URI.create(value))).isInstanceOf(IllegalArgumentException.class);}
}

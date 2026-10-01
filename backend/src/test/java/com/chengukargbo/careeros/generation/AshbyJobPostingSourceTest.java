package com.chengukargbo.careeros.generation;
import static org.assertj.core.api.Assertions.*;
import java.net.URI;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class AshbyJobPostingSourceTest {
 private final URI url=URI.create("https://jobs.ashbyhq.com/example/12345678-1234-1234-1234-123456789abc");
 @Test void retrievesOnlyExactOfficialPostingAndPreservesFullPlainText()throws Exception{
  String text="Official requirements and responsibilities. ".repeat(5);var json=new ObjectMapper();
  String response=json.writeValueAsString(java.util.Map.of("jobs",java.util.List.of(java.util.Map.of("jobUrl",url.toString(),"title","Engineer","descriptionPlain",text))));
  var source=new AshbyJobPostingSource(json,endpoint->{assertThat(endpoint.toString()).isEqualTo("https://api.ashbyhq.com/posting-api/job-board/example");return response;});
  var posting=source.retrieve(url);assertThat(posting.text()).isEqualTo(text.trim());assertThat(posting.postingUrl()).isEqualTo(url.toString());
 }
 @Test void rejectsUntrustedHostsCredentialsPortsAndWrongJobs(){
  var source=new AshbyJobPostingSource(new ObjectMapper(),endpoint->"{\"jobs\":[]}");
  assertThat(source.supports(URI.create("https://jobs.ashbyhq.com.evil.test/example/12345678-1234-1234-1234-123456789abc"))).isFalse();
  assertThat(source.supports(URI.create("https://user@jobs.ashbyhq.com/example/12345678-1234-1234-1234-123456789abc"))).isFalse();
  assertThat(source.supports(URI.create("https://jobs.ashbyhq.com:443/example/12345678-1234-1234-1234-123456789abc"))).isFalse();
  assertThatThrownBy(()->source.retrieve(url)).hasMessageContaining("unavailable or ambiguous");
 }
}

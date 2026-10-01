package com.chengukargbo.careeros.generation;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

@Component
public class AshbyJobPostingSource implements OfficialJobPostingSource {
    interface Fetch { String get(URI uri) throws Exception; }
    private final ObjectMapper json;
    private final Fetch fetch;
    @org.springframework.beans.factory.annotation.Autowired public AshbyJobPostingSource(ObjectMapper json){this(json,AshbyJobPostingSource::get);}
    AshbyJobPostingSource(ObjectMapper json,Fetch fetch){this.json=json;this.fetch=fetch;}
    public boolean supports(URI url){return "https".equals(url.getScheme())&&"jobs.ashbyhq.com".equals(url.getHost())&&url.getPort()==-1&&url.getUserInfo()==null&&url.getPath().matches("/[A-Za-z0-9_-]+/[0-9a-fA-F-]{36}(?:/application)?/?");}
    public Posting retrieve(URI posting){
        if(!supports(posting))throw new BusinessValidationException("Unsupported official Ashby posting identity");
        String[] path=posting.getPath().split("/");
        URI source=URI.create("https://api.ashbyhq.com/posting-api/job-board/"+path[1]);
        String expected="https://jobs.ashbyhq.com/"+path[1]+"/"+path[2];
        try{
            var jobs=json.readTree(fetch.get(source)).path("jobs");List<Posting> matches=new ArrayList<>();
            for(var job:jobs){String url=job.path("jobUrl").asText("").replaceAll("/$","");
                if(!expected.equals(url))continue;
                String text=job.path("descriptionPlain").asText("").trim();
                if(text.length()<100||text.length()>200000)throw new BusinessValidationException("Official job description is empty or outside supported bounds");
                matches.add(new Posting(source.toString(),url,job.path("title").asText(""),text));
            }
            if(matches.size()!=1)throw new BusinessValidationException("Exact official job posting is unavailable or ambiguous");
            return matches.getFirst();
        }catch(BusinessValidationException failure){throw failure;}catch(Exception failure){throw new BusinessValidationException("Official job posting retrieval failed; no applicant information was sent");}
    }
    private static String get(URI uri)throws Exception{
        var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
        var response=client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).GET().build(),HttpResponse.BodyHandlers.ofInputStream());
        try(var body=response.body()){
            if(response.statusCode()!=200)throw new IllegalStateException("Posting source unavailable");
            byte[] bytes=body.readNBytes(4_000_001);if(bytes.length>4_000_000)throw new IllegalStateException("Posting source exceeds bound");
            return new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
        }
    }
}

package com.chengukargbo.careeros.intelligence;
import java.util.*;import java.nio.charset.StandardCharsets;import java.security.MessageDigest;
import org.springframework.stereotype.Service;import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;import tools.jackson.databind.ObjectMapper;
@Service
public class WritingIntelligenceStepService {
 private final JdbcTemplate jdbc;private final ObjectMapper json;
 public WritingIntelligenceStepService(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
 @Transactional(propagation=Propagation.REQUIRES_NEW)
 public void record(Long app,UUID invocation,String purpose,WritingIntelligenceProvider provider,WritingIntelligenceProvider.Request request,WritingIntelligenceProvider.Result output,String outcome){String packet=json.writeValueAsString(request);try{String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(packet.getBytes(StandardCharsets.UTF_8)));jdbc.update("INSERT INTO writing_intelligence_steps(application_id,invocation_id,purpose,provider,model,evidence_fingerprint,request_json,output_json,outcome) VALUES (?,?,?,?,?,?,?,?,?)",app,invocation,purpose,provider.id(),provider.model(),digest,packet,output==null?null:json.writeValueAsString(output),outcome);}catch(Exception e){throw new WritingIntelligenceProvider.Failure("INTELLIGENCE_PERSISTENCE_FAILED","Writing provenance could not be preserved safely");}}
}

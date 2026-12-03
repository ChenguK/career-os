package com.chengukargbo.careeros.jobs.intake;

import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Read-only mode of the existing browser worker. No application identity or credentials. */
@Component
public class BrowserJobReader {
 public record Observation(String state,String sourceUrl,String postingUrl,String title,String company,String text,String location,String method,List<String> missing,java.util.Map<String,Object> diagnostic){
  public Observation(String state,String sourceUrl,String postingUrl,String title,String company,String text,String location,String method,List<String> missing){this(state,sourceUrl,postingUrl,title,company,text,location,method,missing,java.util.Map.of());}
 }
 private final String node;private final Path directory;
 public BrowserJobReader(@Value("${careeros.worker.node:${CAREEROS_WORKER_NODE:node}}")String node,@Value("${careeros.worker.directory:../careeros-worker}")String directory){this.node=node;this.directory=Path.of(directory).toAbsolutePath().normalize();}
 public Observation read(String url){
  Process process=null;
  try{var builder=new ProcessBuilder(node,"dist/index.js").directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
   builder.environment().keySet().removeIf(k->k.startsWith("CAREEROS_"));builder.environment().put("CAREEROS_JOB_INTAKE_URL",url);
   process=builder.start();final Process owned=process;
   var output=java.util.concurrent.CompletableFuture.supplyAsync(()->{try{return new String(owned.getInputStream().readNBytes(1_000_001),StandardCharsets.UTF_8);}catch(java.io.IOException error){throw new java.io.UncheckedIOException(error);}});
   if(!process.waitFor(35,TimeUnit.SECONDS))throw new IllegalStateException();String text=output.get(2,TimeUnit.SECONDS);
   if(process.exitValue()!=0||text.length()>1_000_000)throw new IllegalStateException();
   String prefix="CAREEROS_JOB_DISCOVERY:";String payload=text.lines().filter(l->l.startsWith(prefix)).map(l->l.substring(prefix.length())).findFirst().orElseThrow();
   return new ObjectMapper().readValue(payload,Observation.class);
  }catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException("Browser reading interrupted");}
  catch(Exception failure){throw new IllegalStateException("Read-only browser navigation could not complete");}
  finally{if(process!=null&&process.isAlive()){process.descendants().forEach(ProcessHandle::destroy);process.destroyForcibly();}}
 }
}

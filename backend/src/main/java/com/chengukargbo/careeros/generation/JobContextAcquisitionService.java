package com.chengukargbo.careeros.generation;

import java.net.URI;
import java.util.*;
import org.springframework.stereotype.Service;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

@Service
public class JobContextAcquisitionService {
 public record Result(String state,String sourceUrl,String postingUrl,String title,String fingerprint,String fullText,String message){}
 private final ApplicationRepository applications;private final ApplicationGenerationContextService contexts;
 private final JobContextObservationRepository observations;private final List<OfficialJobPostingSource> sources;
 public JobContextAcquisitionService(ApplicationRepository applications,ApplicationGenerationContextService contexts,JobContextObservationRepository observations,List<OfficialJobPostingSource> sources){this.applications=applications;this.contexts=contexts;this.observations=observations;this.sources=sources;}
 public synchronized Result ensure(Long applicationId){
  var app=applications.findWithJobOpportunityById(applicationId).orElseThrow(()->new BusinessValidationException("Application not found"));
  if(contexts.currentJobFingerprint(applicationId)!=null){var prior=observations.findFirstByApplicationIdOrderByObservedAtDesc(applicationId).orElse(null);return prior==null?new Result("AVAILABLE",null,app.getJobOpportunity().getApplicationUrl(),app.getJobOpportunity().getPositionTitle(),contexts.currentJobFingerprint(applicationId),app.getJobOpportunity().getJobDescription(),null):result("AVAILABLE",prior);}
  URI posting;try{posting=URI.create(app.getJobOpportunity().getApplicationUrl());}catch(Exception invalid){return unavailable("A valid official posting URL is missing");}
  var source=sources.stream().filter(value->value.supports(posting)).findFirst().orElse(null);
  if(source==null)return unavailable("This posting provider has no supported authoritative context retrieval adapter");
  // Retrieval has no surrounding transaction: expected network failures cannot poison local answer entry.
  OfficialJobPostingSource.Posting retrieved;try{retrieved=source.retrieve(posting);}catch(BusinessValidationException failure){return unavailable(failure.getMessage());}
  return result("ACQUIRED",contexts.recordOfficial(applicationId,retrieved));
 }
 /** Snapshot only: periodic controller refresh must never acquire or persist a posting. */
 public Result current(Long applicationId){var app=applications.findWithJobOpportunityById(applicationId).orElseThrow(()->new BusinessValidationException("Application not found"));var fingerprint=contexts.currentJobFingerprint(applicationId);if(fingerprint==null)return unavailable("Authoritative job context is not yet available");var prior=observations.findFirstByApplicationIdOrderByObservedAtDesc(applicationId).orElse(null);return prior==null?new Result("AVAILABLE",null,app.getJobOpportunity().getApplicationUrl(),app.getJobOpportunity().getPositionTitle(),fingerprint,app.getJobOpportunity().getJobDescription(),null):result("AVAILABLE",prior);}
 private Result result(String state,JobContextObservation value){return new Result(state,value.getSourceUrl(),value.getPostingUrl(),value.getSourceTitle(),value.getSourceFingerprint(),value.getFullText(),null);}
 private Result unavailable(String message){return new Result("UNAVAILABLE",null,null,null,null,null,message);}
}

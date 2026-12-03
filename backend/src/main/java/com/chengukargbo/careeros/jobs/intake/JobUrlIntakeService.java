package com.chengukargbo.careeros.jobs.intake;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import com.chengukargbo.careeros.generation.*;
import com.chengukargbo.careeros.jobs.*;
import com.chengukargbo.careeros.jobs.dto.*;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.dto.ApplicationRequest;
import com.chengukargbo.careeros.companies.*;
import com.chengukargbo.careeros.common.url.ApplicationUrlService;
import com.chengukargbo.careeros.preparation.PreparationAuthorityService;

/** URL intake only: no execution, preparation, material or submission authority dependencies. */
@Service
public class JobUrlIntakeService {
 public record Result(String state,String message,JobOpportunityResponse job,Long applicationId,String provider,
   String postingUrl,String sourceUrl,OffsetDateTime observedAt,List<String> missing,PreparationAuthorityService.Constraint eligibility,Map<String,String> preview,Map<String,Object> diagnostic){
  public Result(String state,String message,JobOpportunityResponse job,Long applicationId,String provider,String postingUrl,String sourceUrl,OffsetDateTime observedAt,List<String> missing,PreparationAuthorityService.Constraint eligibility,Map<String,String> preview){this(state,message,job,applicationId,provider,postingUrl,sourceUrl,observedAt,missing,eligibility,preview,Map.of());}
  public Result(String state,String message,JobOpportunityResponse job,Long applicationId,String provider,String postingUrl,String sourceUrl,OffsetDateTime observedAt,List<String> missing,PreparationAuthorityService.Constraint eligibility){this(state,message,job,applicationId,provider,postingUrl,sourceUrl,observedAt,missing,eligibility,Map.of());}
 }
 @org.springframework.beans.factory.annotation.Autowired private BrowserJobReader browser;
 private final List<OfficialJobPostingSource> sources;private final ApplicationUrlService urls;private final JobOpportunityRepository jobs;
 private final JobOpportunityService jobService;private final CompanyRepository companies;private final ApplicationRepository applications;
 private final ApplicationService applicationService;private final ApplicationGenerationContextService contexts;private final PreparationAuthorityService eligibility;
 private final com.chengukargbo.careeros.automation.ApplicationAutomationService automation;
 private final JdbcTemplate jdbc;private final TransactionTemplate transaction;
 public JobUrlIntakeService(List<OfficialJobPostingSource> sources,ApplicationUrlService urls,JobOpportunityRepository jobs,JobOpportunityService jobService,CompanyRepository companies,ApplicationRepository applications,ApplicationService applicationService,ApplicationGenerationContextService contexts,PreparationAuthorityService eligibility,JdbcTemplate jdbc,PlatformTransactionManager manager,com.chengukargbo.careeros.automation.ApplicationAutomationService automation){this.automation=automation;this.sources=sources;this.urls=urls;this.jobs=jobs;this.jobService=jobService;this.companies=companies;this.applications=applications;this.applicationService=applicationService;this.contexts=contexts;this.eligibility=eligibility;this.jdbc=jdbc;transaction=new TransactionTemplate(manager);}
 public Result add(String input){
  Result result;try{result=addObserved(input);}catch(RuntimeException failure){result=failure("PERSISTENCE_FAILED","CareerOS could not save this posting. Retry or review its details manually. No application execution was authorized.");}
  // Small bounded outcome in the existing backend log; never query tokens, descriptions or applicant facts.
  String destination="invalid";try{URI u=URI.create(input);destination=u.getHost()+u.getPath();}catch(RuntimeException ignored){}
  String observed="none";try{URI u=URI.create(result.postingUrl());observed=u.getHost()+u.getPath();}catch(RuntimeException ignored){}
  org.slf4j.LoggerFactory.getLogger(getClass()).info("JOB_URL_INTAKE destination={} observed={} method={} outcome={} duplicate={} fields={} missing={} diagnostic={}",destination,observed,result.provider()==null?"BROWSER_OR_NOT_STARTED":"GENERIC_HTML".equals(result.provider())?"BROWSER_VISIBLE":"OFFICIAL_SOURCE",result.state(),"EXISTING_JOB_FOUND".equals(result.state()),result.job()==null?result.preview().keySet():List.of("title","employer","description","location"),result.missing(),result.diagnostic());
  return result;
 }
 private Result addObserved(String input){
  URI uri;HostedPostingIdentity identity;
  try{String normalized=urls.normalize(input);if(normalized==null||normalized.length()>1000)throw new IllegalArgumentException();uri=URI.create(normalized);if(!"https".equals(uri.getScheme())||uri.getPort()!=-1)throw new IllegalArgumentException();}
  catch(RuntimeException unsafe){return failure("UNSAFE_URL","Enter a public HTTPS job link without credentials or a custom port.");}
  identity=HostedPostingIdentity.from(uri).orElse(null);
  if(identity==null)return browserDiscovery(uri);
  var source=sources.stream().filter(s->s.supports(uri)).findFirst().orElse(null);
  if(source==null)return browserDiscovery(uri);
  OfficialJobPostingSource.Posting posting;
  try{posting=source.discover(uri);validate(identity,posting);}
  catch(PublicPostingHttp.PostingUnavailable absent){return failure("POSTING_UNAVAILABLE","This posting is no longer publicly available. No job or application was changed.");}
  catch(RuntimeException failed){return failure("INFORMATION_INCOMPLETE","CareerOS could not verify the public job information. Check the link and retry, or add the details manually. Nothing was authorized.");}
  // Network acquisition finishes before the short canonical persistence transaction.
  return transaction.execute(status->save(identity,posting));
 }
 private Result browserDiscovery(URI input){
  BrowserJobReader.Observation o;
  try{o=browser.read(input.toString());}catch(RuntimeException failure){return failure("NAVIGATION_FAILED","CareerOS could not read this page safely. Check the link, retry, or add its details manually. Nothing was authorized.");}
  if(!"DISCOVERED".equals(o.state())){
   String message=switch(o.state()){
    case "VERIFICATION_REQUIRED" -> "This page requires browser verification. Open the posting yourself or add its details manually. Nothing was authorized.";
    case "SIGN_IN_REQUIRED" -> "This posting requires sign-in. Add its public details manually. Nothing was authorized.";
    case "POSTING_UNAVAILABLE" -> "This posting is no longer publicly available. Nothing was changed.";
    case "MISSING_JOB_IDENTITY" -> "CareerOS could not identify one job on this page. Use a direct posting link or add its details manually.";
    case "BROWSER_UNAVAILABLE" -> "CareerOS could not start its job reader. Retry after the browser service is available, or add details manually.";
    case "UNSAFE_DESTINATION" -> "This link reached a destination CareerOS cannot safely inspect. Use a public employer posting or add details manually.";
    case "DNS_FAILURE" -> "The posting address could not be resolved. Check the link or try again later.";
    case "TLS_FAILURE" -> "CareerOS could not establish a secure connection to this posting. Check the public employer link.";
    case "CONNECTION_FAILURE" -> "The posting connection failed. Retry later; your entered details are preserved.";
    case "NAVIGATION_TIMEOUT" -> "The posting did not finish loading in time. Retry or review any captured details.";
    case "NAVIGATION_FAILED" -> "The public posting did not load. Check the link and retry, or add its details manually.";
    case "PAGE_INACCESSIBLE" -> "The posting could not be accessed publicly. Check the link or add its details manually.";
    default -> "CareerOS could not verify all job details. Add the missing information manually. Nothing was authorized.";
   };
   Map<String,String> preview=new LinkedHashMap<>();
   if(o.title()!=null)preview.put("Job title",o.title());if(o.company()!=null)preview.put("Employer",o.company());if(o.location()!=null)preview.put("Location",o.location());if(o.text()!=null)preview.put("Description",o.text());
   return new Result(o.state(),message,null,null,null,o.postingUrl(),input.toString(),OffsetDateTime.now(),o.missing()==null?List.of():o.missing(),null,Map.copyOf(preview),o.diagnostic()==null?Map.of():o.diagnostic());
  }
  try{
   String destination=urls.normalize(o.postingUrl());if(destination==null||!destination.startsWith("https:")||o.title()==null||o.title().isBlank()||o.title().length()>200||o.company()==null||o.company().isBlank()||o.company().length()>200||o.text()==null||o.text().length()<100||o.text().length()>200000||o.location()!=null&&o.location().length()>200)throw new IllegalArgumentException();
   // Reuse canonical save, preserving all existing corrections. Browser observation is never official provider authority.
   String stable=browserIdentity(destination);var identity=new HostedPostingIdentity("GENERIC_HTML","browser",stable,destination,destination);
   var details=new OfficialJobPostingSource.Details(o.company(),"GENERIC_HTML",stable,destination,o.location(),RemoteType.UNKNOWN,null,null,null,null,null,null);
   var posting=new OfficialJobPostingSource.Posting(input.toString(),destination,o.title(),o.text(),details);
   return transaction.execute(status->save(identity,posting));
  }catch(RuntimeException invalid){return failure("INFORMATION_INCOMPLETE","The observed job details could not be saved safely. Review the link and add its details manually.");}
 }
 private String browserIdentity(String value){
  URI uri=URI.create(urls.normalize(value));String query=uri.getRawQuery();
  if(query!=null)query=Arrays.stream(query.split("&")).filter(p->!p.matches("(?i)(utm_[^=]*|gclid|fbclid)=.*")).sorted().collect(java.util.stream.Collectors.joining("&"));
  return uri.getScheme()+"://"+uri.getHost()+uri.getRawPath()+(query==null||query.isEmpty()?"":"?"+query);
 }
 private void validate(HostedPostingIdentity i,OfficialJobPostingSource.Posting p){
  if(p==null||p.details()==null||!i.provider().equals(p.details().provider())||!i.id().equals(p.details().postingId())||!HostedPostingIdentity.from(URI.create(p.postingUrl())).map(v->v.key().equals(i.key())).orElse(false)||!HostedPostingIdentity.from(URI.create(p.details().applicationUrl())).map(v->v.key().equals(i.key())).orElse(false)||p.title()==null||p.title().isBlank()||p.title().length()>200||p.text()==null||p.text().length()<100||p.text().length()>200000)throw new IllegalArgumentException("Posting identity or content not verified");
  if(p.details().company()!=null&&p.details().company().length()>200||p.details().location()!=null&&p.details().location().length()>200||p.details().employmentType()!=null&&p.details().employmentType().length()>50)throw new IllegalArgumentException("Posting metadata exceeds supported bounds");
  if(p.details().salaryMin()!=null&&p.details().salaryMax()!=null&&p.details().salaryMin().compareTo(p.details().salaryMax())>0)throw new IllegalArgumentException("Invalid salary range");
 }
 private Result save(HostedPostingIdentity identity,OfficialJobPostingSource.Posting p){
  jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,identity.key());
  var existing=jobs.findAll().stream().filter(j->{try{return identity.provider().equals("GENERIC_HTML")?browserIdentity(j.getApplicationUrl()).equals(identity.id()):HostedPostingIdentity.from(URI.create(j.getApplicationUrl())).map(i->i.key().equals(identity.key())).orElse(false);}catch(Exception invalid){return false;}}).toList();
  if(existing.size()>1)return failure("INFORMATION_INCOMPLETE","Several saved records match this posting. Review those records before adding another.");
  boolean reused=!existing.isEmpty();JobOpportunityResponse job;
  var d=p.details();
  if(reused)job=jobService.findById(existing.getFirst().getId());
  else{
   if(d.company()!=null)jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"intake-company:"+d.company().toLowerCase(Locale.ROOT));
   Company company=d.company()==null?null:companies.findFirstByNameIgnoreCase(d.company()).orElseGet(()->companies.saveAndFlush(new Company(d.company(),null,null,null,null,null,null,null,null,null,null,false)));
   job=jobService.create(new JobOpportunityRequest(company==null?null:company.getId(),p.title(),null,d.location(),d.arrangement(),d.employmentType(),d.currency()==null?null:d.salaryMin(),d.currency()==null?null:d.salaryMax(),d.currency(),d.salaryNotes(),d.applicationUrl(),identity.provider().equals("GENERIC_HTML")?"Browser-observed public posting":"Official "+identity.provider()+" posting",d.datePosted(),null,(short)3,null,p.text(),null));
  }
  final Long jobId=job.id();var app=applications.findByJobOpportunityId(jobId).orElse(null);
  if(app==null){var created=applicationService.createFromImport(new ApplicationRequest(jobId,ApplicationStatus.SAVED,null,null,false,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null));app=applications.findById(created.id()).orElseThrow();}
  PreparationAuthorityService.Constraint assessment;
  if(identity.provider().equals("GENERIC_HTML")){assessment=eligibility.constraint(app.getId());}
  else if(!reused){automation.setAts(app.getId(),com.chengukargbo.careeros.automation.AutomationEnums.AtsType.valueOf(identity.provider()));contexts.recordOfficial(app.getId(),p);assessment=eligibility.evaluate(app.getId());}
  else {contexts.recordOfficial(app.getId(),p,false);assessment=eligibility.constraint(app.getId());} // Preserve all application state, corrections and historical evidence on duplicate intake.
  List<String> missing=new ArrayList<>();if(d.company()==null)missing.add("Employer name could not be verified");if(d.location()==null)missing.add("Location not published");if(d.arrangement()==RemoteType.UNKNOWN)missing.add("Work arrangement unspecified");if(d.salaryMin()==null&&d.salaryMax()==null)missing.add("Compensation not published as a single verified range");if(d.currency()==null&&(d.salaryMin()!=null||d.salaryMax()!=null))missing.add("Compensation currency unspecified");
  String state=reused?"EXISTING_JOB_FOUND":"JOB_ADDED";
  return new Result(state,reused?"Existing job found. Your saved details and application history were preserved.":"Job added. Review its details or start the application when ready.",job,app.getId(),identity.provider(),p.postingUrl(),p.sourceUrl(),OffsetDateTime.now(),List.copyOf(missing),assessment);
 }
 private Result failure(String state,String message){return new Result(state,message,null,null,null,null,null,null,List.of(),null);}
}

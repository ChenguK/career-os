package com.chengukargbo.careeros.preparation;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.answers.ApprovedAnswerService;
import com.chengukargbo.careeros.profile.*;

@Service
@Transactional(readOnly = true)
public class PreparationAuthorityService {
    public enum Source { VERIFIED_APPLICANT_PROFILE, DERIVED_VERIFIED_VALUE, APPROVED_ANSWER, APPLICATION_APPROVED_ANSWER, NO_TRUSTED_ANSWER, CONFLICTING_VERIFIED_VALUES }
    public record Authority(Source source,boolean available,String safeValue) {}
    private final ApplicantProfileRepository profiles; private final ApprovedAnswerService answers;
    public PreparationAuthorityService(ApplicantProfileRepository profiles,ApprovedAnswerService answers){this.profiles=profiles;this.answers=answers;}
    public static final String REMOTE_CONSTRAINT="APPLICANT_CONSTRAINT_DECISION";
    public record Constraint(boolean blocked,String message) {}
    private org.springframework.jdbc.core.JdbcTemplate jdbc;
    private com.chengukargbo.careeros.applications.ApplicationRepository applications;
    private com.chengukargbo.careeros.humanreview.HumanReviewTaskRepository tasks;
    private com.chengukargbo.careeros.applications.lock.ApplicationLockService locks;
    @org.springframework.beans.factory.annotation.Autowired void constraintPersistence(org.springframework.jdbc.core.JdbcTemplate jdbc,com.chengukargbo.careeros.applications.ApplicationRepository applications,com.chengukargbo.careeros.humanreview.HumanReviewTaskRepository tasks,@org.springframework.context.annotation.Lazy com.chengukargbo.careeros.applications.lock.ApplicationLockService locks){this.jdbc=jdbc;this.applications=applications;this.tasks=tasks;this.locks=locks;}
    public Constraint constraint(Long app){
        var decisions=jdbc==null?List.<Map<String,Object>>of():jdbc.queryForList("select e.reason_code from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and e.event_type=? and e.safe_metadata_json->>'constraint'='REMOTE_ONLY' order by e.id desc limit 1",app,REMOTE_CONSTRAINT);
        boolean blocked=!decisions.isEmpty()&&"REMOTE_ONLY_CONFIRMED".equals(decisions.getFirst().get("reason_code"));
        return new Constraint(blocked,blocked?"This position requires office attendance, which conflicts with your confirmed remote-only constraint. Skip this application or explicitly make an exception for this application.":null);
    }
    public void requireEligible(Long app){if(jdbc!=null&&Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from application_locks where application_id=? and lock_state='ARCHIVED')",Boolean.class,app)))throw new com.chengukargbo.careeros.common.exception.BusinessValidationException("This application is archived. Restore it before requesting further processing.");var value=constraint(app);if(value.blocked())throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(value.message());}
    @Transactional public Constraint confirmRemoteConstraint(Long app){
        applications.lockForMaterialSelectionById(app).orElseThrow();
        if(constraint(app).blocked())return constraint(app);
        var task=tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(app,com.chengukargbo.careeros.humanreview.HumanReviewTask.State.RESOLVED).stream().filter(t->com.chengukargbo.careeros.humanreview.HumanReviewService.COVER_LETTER_WRITING_CONTROL.equals(t.getExternalControlId())).findFirst().orElseGet(()->tasks.saveAndFlush(new com.chengukargbo.careeros.humanreview.HumanReviewTask(app,null,com.chengukargbo.careeros.handoff.HumanActionRequest.Category.VERIFY_REQUIRED_MATERIAL,"Cover letter — review the remote-only constraint before drafting for this office-based role.",com.chengukargbo.careeros.humanreview.HumanReviewService.COVER_LETTER_WRITING_CONTROL,null)));
        constraintEvent(task.getId(),"REMOTE_ONLY_CONFIRMED");return constraint(app);
    }
    @Transactional public Constraint decideConstraint(Long app,String decision){
        applications.lockForMaterialSelectionById(app).orElseThrow();
        if(!Set.of("SKIP","OVERRIDE_THIS_APPLICATION").contains(decision))throw new com.chengukargbo.careeros.common.exception.BusinessValidationException("Choose Skip or an explicit exception for this application.");
        if(!constraint(app).blocked())throw new com.chengukargbo.careeros.common.exception.BusinessValidationException("No unresolved constraint decision is available for this application.");
        Long task=jdbc.queryForObject("select e.human_review_task_id from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and e.event_type=? and e.safe_metadata_json->>'constraint'='REMOTE_ONLY' order by e.id desc limit 1",Long.class,app,REMOTE_CONSTRAINT);
        if(decision.equals("SKIP")){locks.archive(app,"Applicant skipped an office-based role because remote work is a hard constraint.");tasks.findById(task).ifPresent(value->{value.resolve();tasks.save(value);});}
        constraintEvent(task,decision);return constraint(app);
    }
    private void constraintEvent(Long task,String decision){jdbc.update("insert into human_intervention_events(human_review_task_id,event_type,resulting_intervention_state,reason_code,safe_metadata_json) values(?,'APPLICANT_CONSTRAINT_DECISION',?,?,cast(? as jsonb))",task,decision.equals("REMOTE_ONLY_CONFIRMED")?"PENDING_USER":"COMPLETED",decision,"{\"constraint\":\"REMOTE_ONLY\",\"scope\":\"THIS_APPLICATION\",\"source\":\"APPLICANT\"}");}
    public Authority resolve(String key){if(key==null)return none();List<Authority> candidates=new ArrayList<>();ApplicantProfile p=profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElse(null);if(p!=null&&p.isVerified()){String value=profileValue(p,key);if(value!=null)candidates.add(new Authority(key.equals("full_name")?Source.DERIVED_VERIFIED_VALUE:Source.VERIFIED_APPLICANT_PROFILE,true,bounded(value)));}answers.findAll().stream().filter(a->a.canonicalKey().equals(key)&&a.effectiveReusable()).map(a->new Authority(Source.APPROVED_ANSWER,true,bounded(display(a.resolvedTextValue(),a.resolvedBooleanValue(),a.resolvedNumberValue(),a.resolvedCurrency())))).filter(a->a.safeValue()!=null).forEach(candidates::add);if(candidates.stream().map(a->comparable(key,a.safeValue())).distinct().count()>1)return new Authority(Source.CONFLICTING_VERIFIED_VALUES,false,null);return candidates.stream().findFirst().orElseGet(this::none);}
    private String comparable(String key,String value){if("phone".equals(key)){String digits=value.replaceAll("[^0-9]","");return digits.length()==11&&digits.startsWith("1")?digits.substring(1):digits;}return value.trim().replaceAll("/$","");}
    public Authority applicationApproved(String value){return value==null||value.isBlank()?none():new Authority(Source.APPLICATION_APPROVED_ANSWER,true,value);}
    private Authority none(){return new Authority(Source.NO_TRUSTED_ANSWER,false,null);}
    private String profileValue(ApplicantProfile p,String key){return switch(key){case "full_name"->ApplicantProfileNameResolver.fullName(p.getFirstName(),p.getLastName());case "first_name"->text(p.getFirstName());case "last_name"->text(p.getLastName());case "preferred_name"->text(p.getPreferredName());case "email"->text(p.getEmail());case "phone"->text(p.getPhone());case "city"->text(p.getCity());case "state_region"->text(p.getStateRegion());case "country"->text(p.getCountry());case "postal_code"->text(p.getPostalCode());case "portfolio_url"->text(p.getPortfolioUrl());case "github_url"->text(p.getGithubUrl());case "linkedin_url"->text(p.getLinkedinUrl());case "willing_to_relocate"->p.getWillingToRelocate()==null?null:p.getWillingToRelocate()?"Yes":"No";case "willing_to_travel"->p.getWillingToTravel()==null?null:p.getWillingToTravel()?"Yes":"No";case "salary_expectation"->p.getMinimumSalary()==null?null:p.getMinimumSalary().toPlainString()+(p.getSalaryCurrency()==null?"":" "+p.getSalaryCurrency());default->null;};}
    private String text(String value){return value==null||value.isBlank()?null:value;}
    private String display(String text,Boolean bool,java.math.BigDecimal number,String currency){if(text!=null)return text;if(bool!=null)return bool?"Yes":"No";return number==null?null:number.toPlainString()+(currency==null?"":" "+currency);}
    private String bounded(String value){return value==null?null:value.length()<=500?value:value.substring(0,500);}
}

@org.springframework.web.bind.annotation.RestController
@org.springframework.web.bind.annotation.RequestMapping("/api/applications/{app}/preparation/constraint")
class PreparationConstraintController {
 private final PreparationAuthorityService authority;
 PreparationConstraintController(PreparationAuthorityService authority){this.authority=authority;}
 record Decision(String decision) {}
 @org.springframework.web.bind.annotation.GetMapping PreparationAuthorityService.Constraint get(@org.springframework.web.bind.annotation.PathVariable Long app){return authority.constraint(app);}
 @org.springframework.web.bind.annotation.PostMapping("/remote-only") PreparationAuthorityService.Constraint confirm(@org.springframework.web.bind.annotation.PathVariable Long app){return authority.confirmRemoteConstraint(app);}
 @org.springframework.web.bind.annotation.PostMapping PreparationAuthorityService.Constraint decide(@org.springframework.web.bind.annotation.PathVariable Long app,@org.springframework.web.bind.annotation.RequestBody Decision body){return authority.decideConstraint(app,body.decision());}
}

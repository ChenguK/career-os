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
    public Authority resolve(String key){if(key==null)return none();List<Authority> candidates=new ArrayList<>();ApplicantProfile p=profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElse(null);if(p!=null&&p.isVerified()){String value=profileValue(p,key);if(value!=null)candidates.add(new Authority(key.equals("full_name")?Source.DERIVED_VERIFIED_VALUE:Source.VERIFIED_APPLICANT_PROFILE,true,bounded(value)));}answers.findAll().stream().filter(a->a.canonicalKey().equals(key)&&a.effectiveReusable()).map(a->new Authority(Source.APPROVED_ANSWER,true,bounded(display(a.resolvedTextValue(),a.resolvedBooleanValue(),a.resolvedNumberValue(),a.resolvedCurrency())))).filter(a->a.safeValue()!=null).forEach(candidates::add);if(candidates.stream().map(a->comparable(key,a.safeValue())).distinct().count()>1)return new Authority(Source.CONFLICTING_VERIFIED_VALUES,false,null);return candidates.stream().findFirst().orElseGet(this::none);}
    private String comparable(String key,String value){if("phone".equals(key)){String digits=value.replaceAll("[^0-9]","");return digits.length()==11&&digits.startsWith("1")?digits.substring(1):digits;}return value.trim().replaceAll("/$","");}
    public Authority applicationApproved(String value){return value==null||value.isBlank()?none():new Authority(Source.APPLICATION_APPROVED_ANSWER,true,value);}
    private Authority none(){return new Authority(Source.NO_TRUSTED_ANSWER,false,null);}
    private String profileValue(ApplicantProfile p,String key){return switch(key){case "full_name"->ApplicantProfileNameResolver.fullName(p.getFirstName(),p.getLastName());case "first_name"->text(p.getFirstName());case "last_name"->text(p.getLastName());case "preferred_name"->text(p.getPreferredName());case "email"->text(p.getEmail());case "phone"->text(p.getPhone());case "city"->text(p.getCity());case "state_region"->text(p.getStateRegion());case "country"->text(p.getCountry());case "postal_code"->text(p.getPostalCode());case "portfolio_url"->text(p.getPortfolioUrl());case "github_url"->text(p.getGithubUrl());case "linkedin_url"->text(p.getLinkedinUrl());case "willing_to_relocate"->p.getWillingToRelocate()==null?null:p.getWillingToRelocate()?"Yes":"No";case "willing_to_travel"->p.getWillingToTravel()==null?null:p.getWillingToTravel()?"Yes":"No";case "salary_expectation"->p.getMinimumSalary()==null?null:p.getMinimumSalary().toPlainString()+(p.getSalaryCurrency()==null?"":" "+p.getSalaryCurrency());default->null;};}
    private String text(String value){return value==null||value.isBlank()?null:value;}
    private String display(String text,Boolean bool,java.math.BigDecimal number,String currency){if(text!=null)return text;if(bool!=null)return bool?"Yes":"No";return number==null?null:number.toPlainString()+(currency==null?"":" "+currency);}
    private String bounded(String value){return value==null?null:value.length()<=500?value:value.substring(0,500);}
}

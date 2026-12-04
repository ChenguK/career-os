package com.chengukargbo.careeros.preparation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Stable ownership and employer/requisition correlation survives local attempt/task replacement. */
@Service
public class HistoricalExecutionInheritanceService {
    private final JdbcTemplate jdbc;

    public HistoricalExecutionInheritanceService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean blocked(Long app) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
   select exists(
    select 1 from applications a join job_opportunities job on job.id=a.job_opportunity_id
    join applications b on b.id<>a.id join job_opportunities other on other.id=b.job_opportunity_id
    left join local_workflow_owners me on me.application_id=a.id
    left join local_workflow_owners sibling on sibling.application_id=b.id
    where a.id=? and (me.application_id is null or sibling.application_id is null or (sibling.tenant_key=me.tenant_key and sibling.applicant_profile_id=me.applicant_profile_id)) and job.company_id is not null and other.company_id=job.company_id
    and (job.id=other.id or (nullif(job.normalized_application_url,'') is not null and regexp_replace(job.normalized_application_url,'/application/?$','')=regexp_replace(other.normalized_application_url,'/application/?$',''))
     or exists(select 1 from application_form_targets x join application_form_targets y on y.external_form_key=x.external_form_key where x.application_id=a.id and y.application_id=b.id and nullif(x.external_form_key,'') is not null))
    and (b.application_date is not null or b.status='APPLIED'
     or exists(select 1 from historical_reconciliation_events h where h.application_id=b.id and h.confirmed_outcome='CONFIRMED_SUBMITTED')
     or exists(select 1 from provider_upload_operations o where o.application_id=b.id and (o.state='CONFIRMED' or %s))
     or exists(select 1 from application_execution_operations r where r.application_id=b.id and r.state not in ('CHANGES_REQUIRED','REVOKED','RECONCILED_NO_APPLICATION_CHANGE')))
   )
   """
                                .formatted(
                                        com.chengukargbo.careeros.reconciliation
                                                .HistoricalReconciliationService.unresolved("o")),
                        Boolean.class,
                        app));
    }
}

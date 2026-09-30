package com.chengukargbo.careeros.humanreview;

import java.time.OffsetDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

@Service @Transactional
public class HumanProviderInputService {
    public record Request(Long preparationSessionId,Long snapshotId,Long preparationApprovalId,Long approvedFieldPlanId,
        String supervisedBrowserSessionId,String provider,String formExternalKey,String externalGroupId,String reasonCode,String sectionLabel) {}
    public record View(Long boundaryId,Long taskId,String state,String provider,String formExternalKey,String externalGroupId,
        String reasonCode,String sectionLabel,Long supervisedBrowserSessionId,OffsetDateTime presentedAt,OffsetDateTime handBackAt,
        OffsetDateTime validatedAt,String validationOutcome) {}
    private final JdbcTemplate jdbc;private final SupervisedBrowserSessionRepository lifecycles;private final HumanInterventionService interventions;
    HumanProviderInputService(JdbcTemplate jdbc,SupervisedBrowserSessionRepository lifecycles,HumanInterventionService interventions){this.jdbc=jdbc;this.lifecycles=lifecycles;this.interventions=interventions;}

    public View create(Long applicationId,Request r){
        if(r==null||!safe(r.provider(),80)||!safe(r.formExternalKey(),255)||!safe(r.externalGroupId(),200)||
            !safe(r.reasonCode(),100)||!r.reasonCode().matches("[A-Z0-9_]+")||!safe(r.sectionLabel(),160))throw invalid();
        var lifecycle=lifecycles.findByOpaqueId(r.supervisedBrowserSessionId()).orElseThrow(()->invalid());
        if(!lifecycle.getApplicationId().equals(applicationId)||!lifecycle.getPreparationSessionId().equals(r.preparationSessionId())||lifecycle.getEndedAt()!=null)throw invalid();
        Integer lineage=jdbc.queryForObject("""
            select count(*) from application_preparation_sessions s
            join form_observation_snapshots snap on snap.id=? and snap.preparation_session_id=s.id
            join preparation_approvals a on a.id=? and a.application_id=s.application_id and a.session_id=s.id and a.snapshot_id=snap.id
            join approved_field_plans p on p.id=? and p.session_id=s.id
            where s.id=? and s.application_id=?""",Integer.class,r.snapshotId(),r.preparationApprovalId(),r.approvedFieldPlanId(),r.preparationSessionId(),applicationId);
        if(lineage==null||lineage!=1)throw invalid();
        var existing=jdbc.query("select id from human_provider_input_boundaries where supervised_browser_session_id=? and external_group_id=?",rs->rs.next()?rs.getLong(1):null,lifecycle.getId(),r.externalGroupId());
        if(existing!=null)return get(existing);
        String explanation="Corporate Tools has a section that needs to be completed directly on its application. Complete the "+r.sectionLabel()+" section, or leave it blank if you don't want to add an item. Then return here and choose Hand Back.";
        var task=interventions.request(applicationId,r.preparationSessionId(),lifecycle.getId(),Category.HUMAN_PROVIDER_INPUT_REQUIRED,explanation,r.externalGroupId(),"HUMAN_PROVIDER_INPUT:"+r.externalGroupId());
        Long id=jdbc.queryForObject("""
            insert into human_provider_input_boundaries(application_id,preparation_session_id,snapshot_id,preparation_approval_id,approved_field_plan_id,
              supervised_browser_session_id,human_review_task_id,provider,form_external_key,external_group_id,reason_code,section_label,state)
            values (?,?,?,?,?,?,?,?,?,?,?,?, 'WAITING_FOR_USER') returning id""",Long.class,applicationId,r.preparationSessionId(),r.snapshotId(),r.preparationApprovalId(),r.approvedFieldPlanId(),lifecycle.getId(),task.getId(),r.provider(),r.formExternalKey(),r.externalGroupId(),r.reasonCode(),r.sectionLabel());
        return get(id);
    }
    public View complete(Long applicationId,Long id,String outcome){
        var view=get(id);if(!view.state().equals("WAITING_FOR_USER")&&!view.state().equals("USER_IN_CONTROL")&&!view.state().equals("HAND_BACK_REQUESTED"))throw invalid();
        if(!"SAFE_PROVIDER_VALIDATION_PASSED".equals(outcome))throw invalid();
        jdbc.update("update human_provider_input_boundaries set state='COMPLETED',hand_back_at=coalesce(hand_back_at,now()),validated_at=now(),validation_outcome=?,updated_at=now() where id=? and application_id=?",outcome,id,applicationId);
        return get(id);
    }
    @Transactional(readOnly=true) public View get(Long id){return jdbc.query("select id,human_review_task_id,state,provider,form_external_key,external_group_id,reason_code,section_label,supervised_browser_session_id,presented_at,hand_back_at,validated_at,validation_outcome from human_provider_input_boundaries where id=?",rs->{if(!rs.next())throw invalid();return new View(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getString(7),rs.getString(8),rs.getLong(9),rs.getObject(10,OffsetDateTime.class),rs.getObject(11,OffsetDateTime.class),rs.getObject(12,OffsetDateTime.class),rs.getString(13));},id);}
    private static boolean safe(String v,int max){return v!=null&&!v.isBlank()&&v.length()<=max;}
    private static BusinessValidationException invalid(){return new BusinessValidationException("Human provider input boundary is invalid");}
}

package com.chengukargbo.careeros.preparation;

import java.time.OffsetDateTime;
import jakarta.persistence.*;

@Entity
@Table(name="preparation_execution_authorizations")
class PreparationExecutionAuthorization {
    enum Result { AUTHORIZED, REFUSED }
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="application_id",nullable=false) private Long applicationId;
    @Column(name="session_id",nullable=false) private Long sessionId;
    @Column(name="requested_approval_id",nullable=false) private Long requestedApprovalId;
    @Column(name="authorized_approval_id") private Long authorizedApprovalId;
    @Column(name="requested_plan_hash",nullable=false,length=64) private String requestedPlanHash;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private Result result;
    @Column(name="refusal_reason",length=50) private String refusalReason;
    @Column(name="occurred_at",nullable=false) private OffsetDateTime occurredAt;
    protected PreparationExecutionAuthorization(){}
    PreparationExecutionAuthorization(Long app,Long session,Long requested,Long authorized,
        String hash,Result result,String reason){applicationId=app;sessionId=session;
        requestedApprovalId=requested;authorizedApprovalId=authorized;requestedPlanHash=hash;
        this.result=result;refusalReason=reason;occurredAt=OffsetDateTime.now();}
    Long getId(){return id;} Long getApplicationId(){return applicationId;} Long getSessionId(){return sessionId;}
    Long getRequestedApprovalId(){return requestedApprovalId;} Long getAuthorizedApprovalId(){return authorizedApprovalId;}
    String getRequestedPlanHash(){return requestedPlanHash;}
    Result getResult(){return result;} String getRefusalReason(){return refusalReason;}
    OffsetDateTime getOccurredAt(){return occurredAt;}
}

package com.chengukargbo.careeros.humanreview;

import java.time.OffsetDateTime;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;
import jakarta.persistence.*;

@Entity @Table(name="application_human_review_tasks")
public class HumanReviewTask {
    public enum CompactStatus { CAPTCHA, QUESTION, REVIEW, MANUAL }
    public enum State { PENDING, IN_PROGRESS, RESOLVED }
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="owner_key",nullable=false) private String ownerKey="PRIMARY";
    @Column(name="application_id",nullable=false) private Long applicationId;
    @Column(name="batch_id") private Long batchId;
    @Enumerated(EnumType.STRING) @Column(nullable=false) private Category category;
    @Enumerated(EnumType.STRING) @Column(name="compact_status",nullable=false) private CompactStatus compactStatus;
    @Column(nullable=false,columnDefinition="text") private String explanation;
    @Enumerated(EnumType.STRING) @Column(nullable=false) private State state=State.PENDING;
    @Column(name="external_control_id") private String externalControlId;
    @Column(name="preparation_session_id") private Long preparationSessionId;
    @Column(name="created_at",nullable=false) private OffsetDateTime createdAt=OffsetDateTime.now();
    @Column(name="resolved_at") private OffsetDateTime resolvedAt;
    @Column(name="updated_at",nullable=false) private OffsetDateTime updatedAt=OffsetDateTime.now();
    protected HumanReviewTask() {}
    public HumanReviewTask(Long applicationId,Long batchId,Category category,String explanation,String externalControlId,Long preparationSessionId){this.applicationId=applicationId;this.batchId=batchId;this.category=category;this.compactStatus=compact(category);this.explanation=explanation;this.externalControlId=externalControlId;this.preparationSessionId=preparationSessionId;}
    static CompactStatus compact(Category category){return switch(category){case COMPLETE_HUMAN_CHALLENGE->CompactStatus.CAPTCHA;case REVIEW_GENERATED_WRITTEN_RESPONSE->CompactStatus.QUESTION;case FINAL_APPLICATION_REVIEW,REVIEW_REQUIRED_FIELDS,VERIFY_REQUIRED_MATERIAL,VERIFY_OPTIONAL_MATERIAL->CompactStatus.REVIEW;case PROVIDER_MANUAL_ACTION->CompactStatus.MANUAL;};}
    public Long getId(){return id;} public Long getApplicationId(){return applicationId;} public Long getBatchId(){return batchId;} public Category getCategory(){return category;} public CompactStatus getCompactStatus(){return compactStatus;} public String getExplanation(){return explanation;} public State getState(){return state;} public String getExternalControlId(){return externalControlId;} public Long getPreparationSessionId(){return preparationSessionId;} public OffsetDateTime getCreatedAt(){return createdAt;}
    public void start(){state=State.IN_PROGRESS;updatedAt=OffsetDateTime.now();}
    public void queue(){state=State.PENDING;updatedAt=OffsetDateTime.now();}
    public void resolve(){state=State.RESOLVED;resolvedAt=updatedAt=OffsetDateTime.now();}
}

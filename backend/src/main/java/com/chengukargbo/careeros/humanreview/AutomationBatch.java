package com.chengukargbo.careeros.humanreview;

import java.time.OffsetDateTime;
import jakarta.persistence.*;

@Entity @Table(name="automation_batches")
public class AutomationBatch {
    public enum Status { ACTIVE, COMPLETED, CANCELLED }
    public enum HumanAvailabilityMode { ASK_EACH_TIME, DEFER_HUMAN_TASKS }
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="owner_key",nullable=false) private String ownerKey="PRIMARY";
    @Enumerated(EnumType.STRING) @Column(nullable=false) private Status status=Status.ACTIVE;
    @Enumerated(EnumType.STRING) @Column(name="human_availability_mode",nullable=false) private HumanAvailabilityMode humanAvailabilityMode=HumanAvailabilityMode.ASK_EACH_TIME;
    @Column(name="created_at",nullable=false) private OffsetDateTime createdAt=OffsetDateTime.now();
    @Column(name="completed_at") private OffsetDateTime completedAt;
    @Column(name="updated_at",nullable=false) private OffsetDateTime updatedAt=OffsetDateTime.now();
    protected AutomationBatch() {}
    public Long getId(){return id;} public String getOwnerKey(){return ownerKey;} public Status getStatus(){return status;} public HumanAvailabilityMode getHumanAvailabilityMode(){return humanAvailabilityMode;}
    public OffsetDateTime getCreatedAt(){return createdAt;} public OffsetDateTime getCompletedAt(){return completedAt;}
    public void deferHumanTasks(){humanAvailabilityMode=HumanAvailabilityMode.DEFER_HUMAN_TASKS;updatedAt=OffsetDateTime.now();}
    public void complete(){status=Status.COMPLETED;completedAt=updatedAt=OffsetDateTime.now();}
}

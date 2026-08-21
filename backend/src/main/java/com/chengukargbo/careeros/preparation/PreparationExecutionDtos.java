package com.chengukargbo.careeros.preparation;

import java.time.OffsetDateTime;
import java.util.List;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public final class PreparationExecutionDtos {
    private PreparationExecutionDtos(){}
    public record ResumeRequest(@NotNull Long sessionId,@NotNull Long preparationApprovalId,
        @NotBlank @Pattern(regexp="^[0-9a-f]{64}$") String planHash){}
    public record Contract(Long applicationId,Long sessionId,Long preparationApprovalId,
        Long executionAuthorizationId,Long approvedFieldPlanId,
        int approvalVersion,String schemaVersion,String planHash,Long snapshotId,
        String snapshotFingerprint,String normalizedFormUrl,OffsetDateTime authorizedAt,
        int expectedExecutableFieldCount,List<FieldPreparationDtos.PlanItemResponse> fields,
        List<String> intentionallyUnmappedOptionalIds,
        List<FrozenMaterial> materials,boolean uploadAuthorized,String submissionMode){}
    public record FrozenMaterial(String externalId,boolean required,Long materialId,
        String materialType,Long fileSize,OffsetDateTime materialUpdatedAt){}
}

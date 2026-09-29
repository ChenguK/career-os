package com.chengukargbo.careeros.humanreview;

import static org.assertj.core.api.Assertions.*;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

class HumanInterventionRecoveryOperationTest {
    private static final String HASH="a".repeat(64);
    private static HumanInterventionRecoveryOperation.Lineage lineage(){return new HumanInterventionRecoveryOperation.Lineage(7L,11L,13L,17L,19L,23L,HASH,29L,3,31L,HASH);}
    @Test void separatesRequestAuthorizationAndExecutionAndExpiresAuthority(){var now=OffsetDateTime.parse("2026-09-28T12:00:00Z");var op=new HumanInterventionRecoveryOperation(lineage(),HASH,HASH,now);assertThat(op.getState()).isEqualTo(HumanInterventionRecoveryOperation.State.AUTHORIZATION_REQUIRED);assertThat(op.isSubmissionAuthorized()).isFalse();assertThatThrownBy(()->op.begin(now)).isInstanceOf(IllegalStateException.class);op.authorize("user",now,now.plusMinutes(15));op.begin(now.plusMinutes(1));op.inProgress();op.waitingForHuman(41L,43L);assertThat(op.getState()).isEqualTo(HumanInterventionRecoveryOperation.State.WAITING_FOR_HUMAN);assertThat(op.getResultingSupervisedBrowserSessionId()).isEqualTo(41L);assertThat(op.getResultingHumanReviewTaskId()).isEqualTo(43L);}
    @Test void expiredAuthorityCannotStartAndOwnershipCannotBeRebound(){var now=OffsetDateTime.parse("2026-09-28T12:00:00Z");var op=new HumanInterventionRecoveryOperation(lineage(),HASH,HASH,now);op.authorize("user",now,now.plusMinutes(15));assertThatThrownBy(()->op.begin(now.plusMinutes(16))).isInstanceOf(IllegalStateException.class);op.bindLifecycle(41L);assertThatThrownBy(()->op.bindLifecycle(42L)).hasMessageContaining("immutable");}
    @Test void scopeIsDeterministicAndIncludesSubmissionExclusion(){assertThat(HumanInterventionRecoveryService.scope(lineage())).isEqualTo(HumanInterventionRecoveryService.scope(lineage())).hasSize(64);var changed=new HumanInterventionRecoveryOperation.Lineage(7L,11L,13L,18L,19L,23L,HASH,29L,3,31L,HASH);assertThat(HumanInterventionRecoveryService.scope(changed)).isNotEqualTo(HumanInterventionRecoveryService.scope(lineage()));}
    @Test void invalidTransitionsFailClosed(){var now=OffsetDateTime.now();var op=new HumanInterventionRecoveryOperation(lineage(),HASH,HASH,now);assertThatThrownBy(op::inProgress).isInstanceOf(IllegalStateException.class);op.fail("PRE_PROVIDER_FAILURE");assertThatThrownBy(()->op.authorize("user",now,now.plusMinutes(15))).isInstanceOf(IllegalStateException.class);}
    @Test void redispatchMayKeepAnAlreadyInProgressOperationInProgress(){var now=OffsetDateTime.now();var op=new HumanInterventionRecoveryOperation(lineage(),HASH,HASH,now);op.authorize("user",now,now.plusMinutes(15));op.begin(now);op.inProgress();op.inProgress();assertThat(op.getState()).isEqualTo(HumanInterventionRecoveryOperation.State.IN_PROGRESS);assertThat(op.isSubmissionAuthorized()).isFalse();}
}

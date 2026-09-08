package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import org.junit.jupiter.api.Test;

class SupervisedPreparationContinuationServiceTest {
    @Test void rejectsAnObsoleteNodeRuntimeBeforeCreatingAnyAuthority() {
        var plans=mock(AtsPreparationPlanService.class);var approvals=mock(PreparationApprovalService.class);
        var executions=mock(PreparationExecutionService.class);var automation=mock(ApplicationAutomationService.class);
        var readyPlan=mockReadyPlan();when(plans.get(1362L)).thenReturn(readyPlan);
        var service=new SupervisedPreparationContinuationService(plans,approvals,executions,automation,"../careeros-worker","/bin/echo");

        assertThatThrownBy(()->service.continueReady(1362L)).isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("requires Node.js 20 or newer");
        verifyNoInteractions(approvals,executions,automation);
    }

    private AtsPreparationPlanDtos.Response mockReadyPlan(){
        var plan=mock(AtsPreparationPlanDtos.Response.class);var summary=mock(AtsPreparationPlanDtos.Summary.class);
        when(plan.summary()).thenReturn(summary);when(summary.automationReady()).thenReturn(true);when(summary.blockedRequired()).thenReturn(0);
        return plan;
    }
}

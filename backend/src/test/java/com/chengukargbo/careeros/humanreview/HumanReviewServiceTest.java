package com.chengukargbo.careeros.humanreview;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

@ExtendWith(MockitoExtension.class)
class HumanReviewServiceTest {
 @Mock HumanReviewTaskRepository tasks; @Mock AutomationBatchRepository batches; @Mock ApplicationRepository applications;
 HumanReviewService service; @BeforeEach void setup(){service=new HumanReviewService(tasks,batches,applications);}
 @Test void summaryUsesQuestionCaptchaReviewManualPriorityAndExposesEveryTaskCount(){var manual=new HumanReviewTask(7L,null,Category.PROVIDER_MANUAL_ACTION,"manual",null,null);var captcha=new HumanReviewTask(7L,null,Category.COMPLETE_HUMAN_CHALLENGE,"captcha",null,null);var question=new HumanReviewTask(7L,null,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"question",null,null);when(tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(7L,HumanReviewTask.State.RESOLVED)).thenReturn(List.of(manual,captcha,question));assertThat(service.summary(7L)).isEqualTo(new HumanReviewService.Summary("QUESTION","question",3));assertThat(service.details(7L)).hasSize(3);}
 @Test void continueAloneCannotResolveFinalReviewAndFailureReturnsItToQueue(){var task=new HumanReviewTask(8L,null,Category.FINAL_APPLICATION_REVIEW,"review",null,null);task.start();when(tasks.findById(2L)).thenReturn(Optional.of(task));assertThatThrownBy(()->service.handBack(8L,2L,true,false)).isInstanceOf(BusinessValidationException.class);assertThat(service.technicalFailure(8L,2L).state()).isEqualTo("PENDING");assertThat(service.handBack(8L,2L,true,true).state()).isEqualTo("RESOLVED");}
}

package com.chengukargbo.careeros.preparation;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.*;
import tools.jackson.databind.ObjectMapper;

class HumanApplicationAnswerCaptureServiceTest {
 @Test void persistsDistinctStableOptionsThatShareTheProviderValueOn(){var fixture=new Fixture();var response=fixture.service.capture(1362L,fixture.request("[{\"externalOptionId\":\"stable-a\",\"value\":\"on\"},{\"externalOptionId\":\"stable-b\",\"value\":\"on\"}]"));assertEquals(1,response.valueCount());verify(fixture.captures).saveAndFlush(any());}
 @Test void rejectsDuplicateStableOptionIdentityAtomically(){var fixture=new Fixture();assertThrows(BusinessValidationException.class,()->fixture.service.capture(1362L,fixture.request("[{\"externalOptionId\":\"stable-a\",\"value\":\"on\"},{\"externalOptionId\":\"stable-a\",\"value\":\"on\"}]")));verify(fixture.captures,never()).saveAndFlush(any());}

 private static final class Fixture {
  final HumanApplicationAnswerCaptureRepository captures=mock(HumanApplicationAnswerCaptureRepository.class);final FormObservationSnapshotRepository snapshots=mock(FormObservationSnapshotRepository.class);final PreparationApprovalRepository approvals=mock(PreparationApprovalRepository.class);final ObservedQuestionRepository questions=mock(ObservedQuestionRepository.class);final SupervisedBrowserSessionRepository browsers=mock(SupervisedBrowserSessionRepository.class);final HumanReviewTaskRepository tasks=mock(HumanReviewTaskRepository.class);final HumanApplicationAnswerCaptureService service=new HumanApplicationAnswerCaptureService(captures,snapshots,approvals,questions,browsers,tasks,new ObjectMapper());final String fingerprint="a".repeat(64);
  Fixture(){var browser=mock(SupervisedBrowserSession.class);when(browser.getId()).thenReturn(90L);when(browser.getApplicationId()).thenReturn(1362L);when(browser.getPreparationSessionId()).thenReturn(1382L);when(browser.getState()).thenReturn(SupervisedBrowserSession.State.REVALIDATING);when(browsers.findByOpaqueId("browser-opaque")).thenReturn(Optional.of(browser));when(captures.findBySupervisedBrowserSessionId(90L)).thenReturn(Optional.empty());
   var task=mock(HumanReviewTask.class);when(task.getId()).thenReturn(53L);when(task.getState()).thenReturn(HumanReviewTask.State.IN_PROGRESS);when(task.getPreparationSessionId()).thenReturn(1382L);when(tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(1362L,HumanReviewTask.State.RESOLVED)).thenReturn(List.of(task));
   var target=mock(ApplicationFormTarget.class);when(target.getExternalFormKey()).thenReturn("ashby:tarro:role");var prep=mock(ApplicationPreparationSession.class);when(prep.getId()).thenReturn(1382L);var snapshot=mock(FormObservationSnapshot.class);when(snapshot.getId()).thenReturn(1373L);when(snapshot.getPreparationSession()).thenReturn(prep);when(snapshot.getFormTarget()).thenReturn(target);when(snapshots.findByIdAndFormTargetApplicationId(1373L,1362L)).thenReturn(Optional.of(snapshot));
   var approval=mock(PreparationApproval.class,RETURNS_DEEP_STUBS);when(approval.getId()).thenReturn(200L);when(approval.getApplication().getId()).thenReturn(1362L);when(approval.getSnapshot().getId()).thenReturn(1373L);when(approvals.findById(200L)).thenReturn(Optional.of(approval));
   var question=mock(ObservedQuestion.class);when(question.getExternalQuestionId()).thenReturn("roles");when(question.getQuestionFingerprint()).thenReturn(fingerprint);when(question.getAnswerType()).thenReturn(AnswerType.MULTI_SELECT);when(question.isActive()).thenReturn(true);when(question.isRequired()).thenReturn(false);var a=option("stable-a");var b=option("stable-b");when(question.getOptions()).thenReturn(List.of(a,b));when(questions.findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(1373L)).thenReturn(List.of(question));when(captures.saveAndFlush(any())).thenAnswer(call->call.getArgument(0));}
  private ObservedOption option(String id){var option=mock(ObservedOption.class);when(option.getExternalOptionId()).thenReturn(id);when(option.getOptionValue()).thenReturn("on");when(option.isActive()).thenReturn(true);return option;}
  HumanApplicationAnswerDtos.CaptureRequest request(String json){return new HumanApplicationAnswerDtos.CaptureRequest(1382L,1373L,200L,"browser-opaque","ASHBY","ashby:tarro:role",OffsetDateTime.now(),List.of(new HumanApplicationAnswerDtos.ValueInput("roles",fingerprint,null,"MULTI_SELECT",json,"USER_SELECTED")));}
 }
}

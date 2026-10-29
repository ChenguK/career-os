package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import com.chengukargbo.careeros.questions.*;
import com.chengukargbo.careeros.questions.QuestionEnums.*;
class QuestionReviewProfileReuseTest {
 final FormObservationSnapshotRepository snapshots=mock(FormObservationSnapshotRepository.class);
 final ObservedQuestionRepository observed=mock(ObservedQuestionRepository.class);
 final QuestionQueueService queue=mock(QuestionQueueService.class);final AtsPreparationPlanService plans=mock(AtsPreparationPlanService.class);
 final JdbcTemplate jdbc=mock(JdbcTemplate.class);final com.chengukargbo.careeros.applications.ApplicationRepository apps=mock(com.chengukargbo.careeros.applications.ApplicationRepository.class);
 final ObservedQuestion q=mock(ObservedQuestion.class);final QuestionDtos.QuestionResponse saved=mock(QuestionDtos.QuestionResponse.class);
 final QuestionReviewService service=new QuestionReviewService(snapshots,observed,queue,plans,jdbc,apps);
 @BeforeEach void setup(){var snapshot=mock(FormObservationSnapshot.class,RETURNS_DEEP_STUBS);when(snapshot.getId()).thenReturn(10L);when(snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(1L)).thenReturn(Optional.of(snapshot));when(observed.findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(10L)).thenReturn(List.of(q));when(q.isActive()).thenReturn(true);when(q.isRequired()).thenReturn(true);when(q.getExternalQuestionId()).thenReturn("name:email");when(q.getQuestionText()).thenReturn("name:email");when(q.getQuestionFingerprint()).thenReturn("current");when(q.getAnswerType()).thenReturn(AnswerType.TEXT);when(q.getOptions()).thenReturn(List.of());when(saved.externalQuestionKey()).thenReturn("name:email");when(saved.observedFingerprint()).thenReturn("current");when(saved.status()).thenReturn(Status.UNANSWERED);when(saved.classification()).thenReturn(Classification.VERIFIED_REUSABLE);when(queue.all(1L)).thenReturn(List.of(saved));plan("VERIFIED_APPLICANT_PROFILE",AtsPreparationPlanDtos.ItemStatus.READY);}
 void plan(String source,AtsPreparationPlanDtos.ItemStatus status){var item=new AtsPreparationPlanDtos.Item(AtsPreparationPlanDtos.ItemKind.QUESTION,"name:email","name:email",true,"TEXT","email",QuestionMappingEnums.MappingState.CONFIRMED,source,status,status!=AtsPreparationPlanDtos.ItemStatus.READY,null,null,null,"Verified profile fact",0);when(plans.get(1L)).thenReturn(new AtsPreparationPlanDtos.Response(1L,10L,"snapshot",List.of(item),null));}
 @Test void resolvedProfileEmailIsNotAnApplicantQuestion(){assertThat(service.get(1L).items()).isEmpty();verify(queue,never()).answer(anyLong(),any(),any());}
 @Test void missingOrConflictingProfileFactStillNeedsReview(){plan("CONFLICTING_VERIFIED_VALUES",AtsPreparationPlanDtos.ItemStatus.NEEDS_PROFILE_INFORMATION);assertThat(service.get(1L).unresolved()).isEqualTo(1);}
 @Test void explicitDraftIsPreserved(){when(saved.proposedAnswer()).thenReturn("applicant draft");assertThat(service.get(1L).items()).hasSize(1);}
 @Test void explicitBlockIsPreserved(){when(saved.status()).thenReturn(Status.BLOCKED);assertThat(service.get(1L).items()).hasSize(1);assertThat(service.get(1L).items().getFirst().state()).isEqualTo("BLOCKED");}
 @Test void sensitiveItemIsPreserved(){when(saved.classification()).thenReturn(Classification.SENSITIVE);assertThat(service.get(1L).items()).hasSize(1);}
 @Test void surveyStillRequiresExactQuestionReview(){var context=mock(QuestionContext.class);when(context.survey()).thenReturn(true);when(q.getContext()).thenReturn(context);assertThat(service.get(1L).items()).hasSize(1);}
 @Test void changedQuestionMustRemainForReview(){when(saved.observedFingerprint()).thenReturn("older");assertThat(service.get(1L).items()).hasSize(1);assertThat(service.get(1L).items().getFirst().state()).isEqualTo("CHANGED");}
 @Test void unverifiedClassificationRemainsBlocked(){var context=mock(QuestionContext.class);when(context.classification()).thenReturn(QuestionContext.FormClassification.UNKNOWN);when(q.getContext()).thenReturn(context);assertThat(service.get(1L).items()).hasSize(1);assertThat(service.get(1L).items().getFirst().state()).isEqualTo("BLOCKED");}
}

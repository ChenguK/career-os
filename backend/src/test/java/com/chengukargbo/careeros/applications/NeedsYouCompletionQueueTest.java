package com.chengukargbo.careeros.applications;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import com.chengukargbo.careeros.applications.dto.ApplicationTrackerResponse;
import com.chengukargbo.careeros.humanreview.HumanReviewService;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;
import com.chengukargbo.careeros.preparation.PreparationNextBoundaryService.Boundary;
class NeedsYouCompletionQueueTest {
 ApplicationRepository applications;HumanReviewService reviews;JdbcTemplate jdbc;ApplicationTrackerService tracker;
 HumanReviewService.TaskView pending=new HumanReviewService.TaskView(9L,2L,null,Category.REVIEW_REQUIRED_FIELDS,"QUESTION","Answer a question","PENDING","field",null,"APPLICANT_QUESTION");
 ApplicationTrackerResponse row(long id,boolean actionable){var r=mock(ApplicationTrackerResponse.class);when(r.applicationId()).thenReturn(id);when(r.nextBoundary()).thenReturn(new Boundary("APPLICATION_QUESTIONS","QUESTION","READY","Answer needed","APPLICANT",actionable,"Answer a question","LOCAL","LOCAL"));return r;}
 @BeforeEach void setup(){applications=mock(ApplicationRepository.class);reviews=mock(HumanReviewService.class);jdbc=mock(JdbcTemplate.class);tracker=spy(new ApplicationTrackerService(null,applications,null,null,null,null,reviews));tracker.setQueueJdbc(jdbc);when(reviews.details(anyLong())).thenReturn(List.of());}
 @Test void preservesCanonicalOrderingAndExcludesNonactionableAndOwnedTasks(){var first=row(2,true);var inactive=row(3,false);var owned=row(4,true);var browser=row(5,true);doReturn(List.of(first,inactive,owned,browser)).when(tracker).needsYouQueue();when(reviews.details(4L)).thenReturn(List.of(new HumanReviewService.TaskView(11L,4L,null,Category.REVIEW_REQUIRED_FIELDS,"QUESTION","Owned","IN_PROGRESS","field",null,"APPLICANT_QUESTION")));when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(5L))).thenReturn(true);assertThat(tracker.completionQueue()).containsExactly(first);}
 @Test void rechecksEligibilityUnderApplicationLockAndStartsOnlyTheSelectedTask(){doReturn(List.of(row(2,true))).when(tracker).needsYouQueue();when(applications.lockForMaterialSelectionById(2L)).thenReturn(Optional.of(mock(Application.class)));when(reviews.details(2L)).thenReturn(List.of(pending));when(reviews.reconcileQueue(2L)).thenReturn(pending);when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(9L),eq(2L))).thenReturn(true);assertThat(tracker.claimCompletionTask(2L)).isEqualTo(new ApplicationTrackerService.CompletionClaim(2L,9L));verify(applications).lockForMaterialSelectionById(2L);verify(reviews).start(2L,9L);verifyNoMoreInteractions(applications);}
 @Test void rejectsStaleOrAlreadyClaimedSelectionWithoutStartingAnyTask(){doReturn(List.of(row(2,true))).when(tracker).needsYouQueue();when(applications.lockForMaterialSelectionById(2L)).thenReturn(Optional.of(mock(Application.class)));when(reviews.details(2L)).thenReturn(List.of(new HumanReviewService.TaskView(9L,2L,null,Category.REVIEW_REQUIRED_FIELDS,"QUESTION","Owned","IN_PROGRESS","field",null,"APPLICANT_QUESTION")));assertThatThrownBy(()->tracker.claimCompletionTask(2L)).hasMessageContaining("no longer available");verify(reviews,never()).start(anyLong(),anyLong());}
 @Test void staleOrCancelledPendingTaskIsNotOffered(){doReturn(List.of(row(2,true))).when(tracker).needsYouQueue();when(reviews.details(2L)).thenReturn(List.of(pending));when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(9L),eq(2L))).thenReturn(false);assertThat(tracker.completionQueue()).isEmpty();}
 @Test void jobEditorWorkStaysInCanonicalQueueWithoutAnUnclaimableControllerHandoff(){var link=row(2,true);when(link.nextBoundary()).thenReturn(new Boundary("APPLICATION_LINK","MANUAL","APPLICATION_URL_REQUIRED","Fix link","USER",true,"Fix Application Link","JOB_EDITOR","PAUSE"));doReturn(List.of(link)).when(tracker).needsYouQueue();assertThat(tracker.needsYouQueue()).containsExactly(link);assertThat(tracker.completionQueue()).isEmpty();verify(reviews,never()).reconcileQueue(anyLong());}
}

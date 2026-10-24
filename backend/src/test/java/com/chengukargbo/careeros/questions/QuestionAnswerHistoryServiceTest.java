package com.chengukargbo.careeros.questions;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import com.chengukargbo.careeros.applications.Application;

class QuestionAnswerHistoryServiceTest {
 @Test void keepsNarrativeAndExecutableNumericAnswerAsDistinctApplicationScopedEvidence(){
  var jdbc=mock(JdbcTemplate.class);var service=new QuestionAnswerHistoryService(jdbc);var question=mock(ApplicationQuestion.class);var application=mock(Application.class);
  when(application.getId()).thenReturn(2L);when(question.getApplication()).thenReturn(application);when(question.getId()).thenReturn(1L);when(question.getQuestionText()).thenReturn("How many years of Python experience?");when(question.getStatus()).thenReturn(QuestionEnums.Status.APPROVED);when(question.getClassification()).thenReturn(QuestionEnums.Classification.CONTEXTUAL);
  when(question.getAnswerType()).thenReturn(QuestionEnums.AnswerType.TEXT);when(question.getApprovedAnswer()).thenReturn("Learned Python six years ago; used it intermittently.");service.capture(question);
  when(question.getAnswerType()).thenReturn(QuestionEnums.AnswerType.NUMBER);when(question.getApprovedAnswer()).thenReturn("6");service.capture(question);
  var answers=ArgumentCaptor.forClass(String.class);verify(jdbc,times(2)).update(contains("application_question_answer_history"),eq(1L),eq(2L),anyString(),answers.capture(),anyString(),eq("APPROVED"),eq("CONTEXTUAL"),contains("not reusable answer authority"),anyString(),isNull(),isNull());
  assertThat(answers.getAllValues()).containsExactly("Learned Python six years ago; used it intermittently.","6");
 }
}

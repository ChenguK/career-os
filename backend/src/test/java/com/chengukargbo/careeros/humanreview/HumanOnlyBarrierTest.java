package com.chengukargbo.careeros.humanreview;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.generation.ApplicationGenerationContextService;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

class HumanOnlyBarrierTest {
 @Test void controllerInstructionExplainsBoundaryWithoutReadingOrGeneratingApplicantContext(){
  var tasks=mock(HumanReviewTaskRepository.class);
  var contexts=mock(ApplicationGenerationContextService.class);
  var task=mock(HumanReviewTask.class);
  when(tasks.findById(2L)).thenReturn(Optional.of(task));
  when(task.getApplicationId()).thenReturn(1L);
  when(task.getCategory()).thenReturn(Category.REVIEW_GENERATED_WRITTEN_RESPONSE);
  when(task.getExplanation()).thenReturn("QUESTION: Write your letter | EMPLOYER_INSTRUCTION: Please, don't use AI.");
  var packet=new QuestionAssistanceService(tasks,contexts).get(1L,2L);
  assertThat(packet.mode()).isEqualTo(QuestionAssistanceService.Mode.HUMAN_ONLY_NO_AI_ASSISTANCE);
  assertThat(packet.employerInstruction()).contains("write this response yourself","without AI assistance","personalized outline","original instructions");
  assertThat(packet.suggestion()).isNull();assertThat(packet.relevantFacts()).isEmpty();assertThat(packet.ideaPrompts()).isEmpty();
  verifyNoInteractions(contexts);
 }
}

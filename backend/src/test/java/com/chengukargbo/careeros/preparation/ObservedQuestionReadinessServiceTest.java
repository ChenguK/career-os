package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.questions.QuestionEnums.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class ObservedQuestionReadinessServiceTest {
    private final FormObservationSnapshotRepository snapshots = mock(FormObservationSnapshotRepository.class);
    private final ObservedQuestionRepository questions = mock(ObservedQuestionRepository.class);
    private final ObservedQuestionReadinessService service = new ObservedQuestionReadinessService(snapshots, questions);

    @Test void onlyLatestActiveUnownedRequiredQuestionsBlock() {
        FormObservationSnapshot snapshot = mock(FormObservationSnapshot.class);
        when(snapshot.getId()).thenReturn(4L);
        when(snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(9L)).thenReturn(Optional.of(snapshot));
        var name = new ObservedQuestion(snapshot,"name","Name",AnswerType.TEXT,true,true,0,"a");
        var email = new ObservedQuestion(snapshot,"email","Email",AnswerType.TEXT,true,true,1,"b");
        var optional = new ObservedQuestion(snapshot,"optional","Optional",AnswerType.TEXT,false,true,2,"c");
        var inactive = new ObservedQuestion(snapshot,"inactive","Old required",AnswerType.TEXT,true,false,3,"d");
        when(questions.findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(4L))
            .thenReturn(List.of(name,email,optional,inactive));

        assertThat(service.unresolvedRequired(9L, Set.of("email"))).isEqualTo(1);
    }

    @Test void simpleClosureShapeCountsThreeRequiredAndIgnoresFourOptionalQuestions() {
        FormObservationSnapshot snapshot = mock(FormObservationSnapshot.class);
        when(snapshot.getId()).thenReturn(7L);
        when(snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(9L)).thenReturn(Optional.of(snapshot));
        when(questions.findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(7L)).thenReturn(List.of(
            observed(snapshot,"name","Name",true,0),
            observed(snapshot,"email","Email",true,1),
            observed(snapshot,"linkedin","LinkedIn Profile",true,2),
            observed(snapshot,"authorization","Work authorization",false,3),
            observed(snapshot,"sponsorship","Sponsorship",false,4),
            observed(snapshot,"onsite","NYC and onsite",false,5),
            observed(snapshot,"relocation","Relocation without assistance",false,6)
        ));

        assertThat(service.unresolvedRequired(9L, Set.of())).isEqualTo(3);
    }

    private ObservedQuestion observed(FormObservationSnapshot snapshot,String id,String text,boolean required,int order) {
        return new ObservedQuestion(snapshot,id,text,AnswerType.TEXT,required,true,order,id+"-fingerprint");
    }
}

package com.chengukargbo.careeros.intelligence;
import static org.assertj.core.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
@SpringBootTest @Transactional
class ApplicantKnowledgePostgresTest {
 @Autowired ApplicantKnowledgeService service;
 @Test void originalsSurviveCorrectionsAndSkippedQuestionsNeverBecomeFacts(){
  var meaning=new ApplicantKnowledgeService.Meaning("approximately six years ago","on-and-off use",null,"intermittent",null,List.of("EDUCATION","PERSONAL_PROJECT"),List.of("Fixture project"),List.of(),"bootcamp",List.of());
  var first=service.save(new ApplicantKnowledgeService.Input("Fixture language",ApplicantKnowledgeService.Kind.SKILL,"I first learned during training and have used it intermittently.",meaning,ApplicantKnowledgeService.Disposition.APPROVED,null,null));
  var corrected=service.save(new ApplicantKnowledgeService.Input("Fixture language",ApplicantKnowledgeService.Kind.SKILL,"I first learned during training; most use was in personal projects.",meaning,ApplicantKnowledgeService.Disposition.APPROVED,first.id(),null));
  assertThat(service.history()).filteredOn(v->v.id().equals(first.id())).singleElement().satisfies(v->assertThat(v.originalLanguage()).isEqualTo(first.originalLanguage()));
  assertThat(service.approvedFor("Fixture language")).singleElement().satisfies(v->{assertThat(v.id()).isEqualTo(corrected.id());assertThat(v.meaning().professionalDuration()).isNull();});
  service.save(new ApplicantKnowledgeService.Input("Fixture motivation",ApplicantKnowledgeService.Kind.CAREER_STORY,"",null,ApplicantKnowledgeService.Disposition.SKIPPED,null,null));
  assertThat(service.approvedFor("Fixture motivation")).isEmpty();
 }
}

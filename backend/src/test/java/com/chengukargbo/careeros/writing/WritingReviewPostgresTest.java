package com.chengukargbo.careeros.writing;
import static org.assertj.core.api.Assertions.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Isolated workspace fixtures; all rows roll back, never changes a live application's state. */
@SpringBootTest @Transactional
class WritingReviewPostgresTest {
 @Autowired WritingContentRepository contents;@Autowired WritingRevisionRepository revisions;
 @Autowired WritingReviewService reviews;@Autowired WritingWorkspaceService workspaces;@Autowired JdbcTemplate jdbc;
 @Autowired WritingArtifactRepository artifacts;@Autowired com.chengukargbo.careeros.materials.CareerMaterialRepository materials;
 @Autowired com.chengukargbo.careeros.applications.ApplicationRepository applications;@Autowired com.chengukargbo.careeros.profile.ApplicantProfileRepository profiles;
 Long app,content,revision;
 @BeforeEach void fixture(){
  app=jdbc.queryForObject("SELECT min(id) FROM applications WHERE id NOT IN (9354,2517)",Long.class);
  Assumptions.assumeTrue(app!=null,"An existing non-acceptance application is required for a rolled-back workspace fixture");
  var owner=contents.saveAndFlush(new WritingContent(app,null,"FIXTURE:"+UUID.randomUUID(),"Fixture","Review fixture",WritingContent.AiPolicy.AI_ALLOWED,WritingContent.RequestType.OTHER));content=owner.getId();
  revision=revisions.saveAndFlush(new WritingRevision(owner,1,null,null,"Built tools—using \"A\",\"B\".",WritingRevision.Authorship.AI_GENERATED)).getId();
 }
 @Test void acceptanceCreatesSuccessorAndPreservesOriginalAndLedger(){
  var suggestion=reviews.inspect(app,content).getFirst();
  var next=reviews.decide(app,content,suggestion.id(),new WritingReviewService.Decision(revision,"ACCEPTED",null));
  assertThat(next.content()).isEqualTo("Built tools, using \"A\",\"B\".");
  assertThat(next.authorship()).isEqualTo("AI_GENERATED_USER_EDITED");assertThat(next.revisionStatus()).isEqualTo("DRAFT");
  assertThat(revisions.findById(revision).orElseThrow().getContent()).isEqualTo("Built tools—using \"A\",\"B\".");
  assertThat(jdbc.queryForObject("SELECT disposition FROM writing_review_decisions WHERE suggestion_id=?",String.class,suggestion.id())).isEqualTo("ACCEPTED");
  assertThat(jdbc.queryForObject("SELECT successor_revision_id FROM writing_review_decisions WHERE suggestion_id=?",Long.class,suggestion.id())).isEqualTo(next.revisionId());
  assertThat(reviews.history(app,content)).singleElement().satisfies(d->{assertThat(d.original()).isEqualTo("—");assertThat(d.replacement()).isEqualTo(", ");assertThat(d.chosenText()).isEqualTo(", ");assertThat(d.successorRevisionId()).isEqualTo(next.revisionId());});
  assertThatThrownBy(()->reviews.decide(app,content,suggestion.id(),new WritingReviewService.Decision(revision,"ACCEPTED",null))).hasMessageContaining("revision changed");
 }
 @Test void rejectionKeepsTextAndDoesNotPromoteAnyPreference(){
  var suggestion=reviews.inspect(app,content).getFirst();long preferences=jdbc.queryForObject("SELECT count(*) FROM writing_style_dispositions",Long.class);
  var next=reviews.decide(app,content,suggestion.id(),new WritingReviewService.Decision(revision,"REJECTED",null));
  assertThat(next.revisionId()).isEqualTo(revision);assertThat(reviews.get(app,content).getFirst().disposition()).isEqualTo("REJECTED");
  assertThat(jdbc.queryForObject("SELECT count(*) FROM writing_style_dispositions",Long.class)).isEqualTo(preferences);
  assertThatThrownBy(()->reviews.decide(app,content,suggestion.id(),new WritingReviewService.Decision(revision,"ACCEPTED",null))).hasMessageContaining("already has");
 }
 @Test void staleEditorCannotOverwriteAnAcceptedSuccessor(){
  var suggestion=reviews.inspect(app,content).getFirst();reviews.decide(app,content,suggestion.id(),new WritingReviewService.Decision(revision,"ACCEPTED",null));
  assertThatThrownBy(()->workspaces.saveVersioned(app,content,"Stale overwrite",revision)).hasMessageContaining("revision changed");
  assertThat(workspaces.get(app,content).content()).startsWith("Built tools, ");
 }
 @Test void editingInvalidatesSelectedDocumentWithoutDeletingItsEvidence(){
  var old=revisions.findById(revision).orElseThrow();old.approve();
  var profile=profiles.findByProfileKey(com.chengukargbo.careeros.profile.ApplicantProfile.PRIMARY_PROFILE_KEY).orElseThrow();
  byte[] bytes="Fixture document".getBytes(java.nio.charset.StandardCharsets.UTF_8);
  var material=materials.saveAndFlush(com.chengukargbo.careeros.materials.CareerMaterial.userWritingArtifact(profile,applications.findById(app).orElseThrow(),"fixture.pdf","application/pdf","fixture-not-stored",bytes,"0".repeat(64),"{}",old.getContent()));
  var artifact=artifacts.saveAndFlush(new WritingArtifact(old,material,WritingArtifact.Format.PDF,"fixture.pdf","application/pdf",bytes.length,"0".repeat(64),"fixture"));artifact.select();
  assertThat(material.isActive()).isTrue();
  var next=workspaces.saveVersioned(app,content,"User edited successor",revision);
  assertThat(artifact.isSelected()).isFalse();assertThat(material.isActive()).isFalse();assertThat(artifacts.findById(artifact.getId())).isPresent();
  assertThat(old.getContent()).isEqualTo("Built tools—using \"A\",\"B\".");assertThat(next.revisionStatus()).isEqualTo("DRAFT");
 }
 @Test void editedReplacementIsUserControlledAndApprovalIsWordingOnly(){
  var suggestion=reviews.inspect(app,content).getFirst();
  var next=reviews.decide(app,content,suggestion.id(),new WritingReviewService.Decision(revision,"EDITED","; "));
  assertThat(next.content()).isEqualTo("Built tools; using \"A\",\"B\".");
  assertThat(reviews.history(app,content)).singleElement().satisfies(d->{assertThat(d.disposition()).isEqualTo("EDITED");assertThat(d.original()).isEqualTo("—");assertThat(d.replacement()).isEqualTo(", ");assertThat(d.chosenText()).isEqualTo("; ");});
  assertThat(workspaces.approve(app,content,next.revisionId()).revisionStatus()).isEqualTo("APPROVED");
  assertThat(jdbc.queryForObject("SELECT count(*) FROM writing_artifacts WHERE writing_revision_id=?",Long.class,next.revisionId())).isZero();
  assertThatThrownBy(()->workspaces.approve(app,content,revision)).hasMessageContaining("revision changed");
 }
}

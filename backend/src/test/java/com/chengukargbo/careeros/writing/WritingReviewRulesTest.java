package com.chengukargbo.careeros.writing;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
class WritingReviewRulesTest {
 @Test void flagsFormattingAndStructureWithoutChangingText(){
  String text="My project used \"React\",\"TypeScript\",\"FastAPI\"—the exact stack.\n\nKey fit points:\n- One point";
  assertThat(WritingReviewRules.inspect(text)).extracting(WritingReviewRules.Finding::key).contains("EM_DASH","QUOTED_TECHNOLOGY_LIST","FIT_POINTS_SECTION","BULLET_STRUCTURE","BROAD_LANGUAGE");
  assertThat(text).contains("\"React\",\"TypeScript\"");
 }
 @Test void longQuotedPassageAndLiteralEscapesAreSeparateFindings(){
  assertThat(WritingReviewRules.inspect("\""+"source passage ".repeat(12)+"\"\\n")).extracting(WritingReviewRules.Finding::key).containsExactly("LONG_QUOTED_PASSAGE","ESCAPED_FORMATTING");
 }
 @Test void semanticSupportIsNotPretended(){
  var finding=WritingReviewRules.inspect("I built robust solutions.").getFirst();
  assertThat(finding.message()).contains("cannot establish semantic support");
  assertThat(WritingReviewRules.inspect("Thank you for considering my application.")).isEmpty();
 }
 @Test void scaffoldHasNoBodyButConciseLettersAreAllowed(){
  assertThat(WritingReviewRules.substantiveBody("October 26, 2026\n\nDear Hiring Manager,\n\nBest,\nApplicant Name")).isFalse();
  assertThat(WritingReviewRules.substantiveBody("Dear Hiring Manager,\n[Your body here]\nSincerely,\nApplicant")).isFalse();
  assertThat(WritingReviewRules.substantiveBody("Dear Hiring Manager,\nI built the verified application described in my résumé.\nBest,\nApplicant")).isTrue();
 }
}

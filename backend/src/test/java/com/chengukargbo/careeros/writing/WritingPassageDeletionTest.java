package com.chengukargbo.careeros.writing;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;

class WritingPassageDeletionTest {
 private String remove(String body,String target){int start=body.indexOf(target);return WritingPassageService.removePassage(body,start,start+target.length());}
 @Test void boundaryCleanupNeverRewritesOtherWriting(){
  assertThat(remove("Opening.\n\nSupported sentence. Redundant sentence.\n\nFollowing paragraph.\n\nSignature.","Redundant sentence.")).isEqualTo("Opening.\n\nSupported sentence.\n\nFollowing paragraph.\n\nSignature.");
  assertThat(remove("First. Target. Next.","Target.")).isEqualTo("First. Next.");
  assertThat(remove("First.\n\nTarget paragraph.\n\nNext.","Target paragraph.")).isEqualTo("First.\n\nNext.");
  assertThat(remove("Target.\n\nNext.","Target.")).isEqualTo("Next.");
  assertThat(remove("First.\n\nTarget.","Target.")).isEqualTo("First.");
  assertThat(remove("Target.","Target.")).isEmpty();
  assertThat(remove("Odd  spacing — untouched.\n\nTarget.\n\nNext,  punctuation!\nSignature", "Target.")).isEqualTo("Odd  spacing — untouched.\n\nNext,  punctuation!\nSignature");
 }
 @Test void invalidBoundariesReject(){assertThatThrownBy(()->WritingPassageService.removePassage("Text",-1,4)).hasMessageContaining("safely identify");assertThatThrownBy(()->WritingPassageService.removePassage("Text",0,99)).hasMessageContaining("safely identify");}
}

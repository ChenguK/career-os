package com.chengukargbo.careeros.writing;
import static org.assertj.core.api.Assertions.*;import org.junit.jupiter.api.Test;
class CurrentWritingAnchorTest {
 @Test void transportEscapesAreResolvedWithoutRewritingSource(){String text="I built tools, \"Quoted fact.\"\nNext paragraph.";String saved="I built tools, \\\"Quoted fact.\\\"";var anchor=CurrentWritingEvidenceService.anchor(text,saved);assertThat(text.substring(anchor.start(),anchor.end())).isEqualTo("I built tools, \"Quoted fact.\"");assertThat(saved).contains("\\\"");}
 @Test void normalizedSpansRetainExactCurrentOffsets(){String text="Start.\n- data‑visualization\n- other";var anchor=CurrentWritingEvidenceService.anchor(text,"- data-visualization\\n- other");assertThat(text.substring(anchor.start(),anchor.end())).isEqualTo("- data‑visualization\n- other");}
 @Test void ambiguousAndStaleAnchorsStayBlocked(){assertThat(CurrentWritingEvidenceService.anchor("Same. Same.","Same.").start()).isNegative();assertThat(CurrentWritingEvidenceService.anchor("Current paragraph","Old paragraph").start()).isNegative();}
}

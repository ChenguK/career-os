package com.chengukargbo.careeros.intelligence;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
class WritingStyleProvenanceTest {
 @Test void basicComposerIsNotRelabeledAsModelWriting(){assertThat(WritingStyleService.provenance("AI_GENERATED","{\"writingSource\":\"CareerOS deterministic cover-letter composer; no AI model\"}")).isEqualTo("DETERMINISTIC_GENERATED");}
 @Test void approvalAloneDoesNotMakeAiWritingAUserStyleSample(){assertThat(new WritingStyleService.Source("REVISION",3L,9354L,"Letter","Text","AI_GENERATED",true,"USE","TRADITIONAL",null).eligible()).isFalse();}
 @Test void missingOrMalformedEvidenceDoesNotInventAuthorship(){assertThat(WritingStyleService.provenance("USER",null)).isEqualTo("LEGACY_UNKNOWN");assertThat(WritingStyleService.provenance("AI_GENERATED","not json")).isEqualTo("AUTHORSHIP_UNCERTAIN");}
}

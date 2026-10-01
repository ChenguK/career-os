package com.chengukargbo.careeros.humanreview;
import static org.assertj.core.api.Assertions.assertThat;import java.nio.file.*;import org.junit.jupiter.api.Test;
class HumanFinalizationMigrationTest{
 @Test void recordsProviderNeutralTransferAndUserReportedSubmissionProvenance()throws Exception{String sql=Files.readString(Path.of("src/main/resources/db/migration/V89__add_human_finalization_boundaries.sql"));assertThat(sql).contains("HUMAN_FINALIZATION","AUTONOMOUS","SUPERVISED_SUBMISSION","MANUAL","browser_live_at_transfer","submission_outcome","outcome_provenance","outcome_at");assertThat(sql).doesNotContain("captcha_token","project_description");}
 @Test void exposesAllProviderExecutionModes(){assertThat(HumanFinalizationService.ExecutionMode.values()).extracting(Enum::name).containsExactly("AUTONOMOUS","SUPERVISED_SUBMISSION","HUMAN_FINALIZATION","MANUAL");}
}

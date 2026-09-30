package com.chengukargbo.careeros.humanreview;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class PostHumanBoundaryContinuationMigrationTest {
    @Test void preservesCompletedBoundaryWhileRecordingLaterContinuationOutcome() throws Exception {
        String sql=Files.readString(Path.of("src/main/resources/db/migration/V86__record_post_human_boundary_continuation.sql"));
        assertThat(sql).contains("post_completion_state","FAILED_BROWSER_RETAINED","FAILED_BROWSER_LOST","next_boundary");
        assertThat(sql).doesNotContain("drop table","delete from human_provider_input_boundaries");
    }
}

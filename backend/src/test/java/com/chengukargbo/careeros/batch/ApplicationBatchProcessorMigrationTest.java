package com.chengukargbo.careeros.batch;
import static org.assertj.core.api.Assertions.assertThat;import java.nio.file.*;import org.junit.jupiter.api.Test;
class ApplicationBatchProcessorMigrationTest{
 @Test void persistsOneActiveProcessorOwnerPerBatch()throws Exception{String sql=Files.readString(Path.of("src/main/resources/db/migration/V90__add_application_batch_processor_runs.sql"));assertThat(sql).contains("application_batch_processor_runs","worker_pid","safe_failure","where state in ('STARTING','RUNNING')");}
}

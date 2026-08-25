package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.file.*;
import org.junit.jupiter.api.Test;

class SubmissionCoreIsolationTest {
    @Test void genericSubmissionCoreContainsNoAshbyProtocolOrResponseNames() throws Exception {
        for(String file:new String[]{"SubmissionService.java","SubmissionDtos.java","SubmissionAuthorization.java",
            "SubmissionAttemptResult.java","SubmissionProviderVerification.java","SubmissionProviderPolicy.java",
            "SubmissionProviderPolicyRegistry.java"}){
            String source=Files.readString(Path.of("src/main/java/com/chengukargbo/careeros/preparation",file));
            assertThat(source).doesNotContain("ApiSubmitMultipleFormsAction","non-user-graphql","FormSubmitSuccess",
                "FormRender","jobs.ashbyhq.com");
        }
    }
}

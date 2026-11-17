package com.chengukargbo.careeros.preparation;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static com.chengukargbo.careeros.preparation.SupervisedPreparationContinuationService.*;

class ApplicantLedWorkerOriginTest {
    @Test void overrideDoesNotChangeDefault(){
        assertThat(applicantLedApiOrigin(DEFAULT_WORKER_API_ORIGIN)).isEqualTo("http://127.0.0.1:8080");
        assertThat(applicantLedApiOrigin("http://127.0.0.1:9876")).isEqualTo("http://127.0.0.1:9876");
        assertThat(applicantLedApiOrigin(DEFAULT_WORKER_API_ORIGIN)).isEqualTo("http://127.0.0.1:8080");
    }

    @Test void rejectsExternalAndNonOriginUrls(){
        for(String url:new String[]{"https://example.invalid","http://127.0.0.1","http://127.0.0.1:8080/api","http://user@127.0.0.1:8080"})
            assertThatThrownBy(()->applicantLedApiOrigin(url)).hasMessageContaining("loopback");
    }
}

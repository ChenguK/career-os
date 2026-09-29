package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class FinalReviewCompletenessServiceTest {
    private final FinalReviewCompletenessService service = new FinalReviewCompletenessService(new ObjectMapper());

    @Test void unresolvedRepeatableGroupBlocksCertification() {
        FormObservationSnapshot snapshot = new FormObservationSnapshot(null,null,1,"a".repeat(64));
        snapshot.customContract("""
            {"groups":[{"externalGroupId":"provider:projects","childExternalIds":[],"repeatable":true}]}
            """);
        assertThat(service.blockers(snapshot)).containsExactly(FinalReviewCompletenessService.UNRESOLVED_REPEATABLE_GROUP);
    }

    @Test void representedRepeatableInstancesDoNotBlockCertification() {
        FormObservationSnapshot snapshot = new FormObservationSnapshot(null,null,1,"a".repeat(64));
        snapshot.customContract("""
            {"groups":[{"externalGroupId":"provider:project:a","childExternalIds":["provider:project:a:name"],"repeatable":true}]}
            """);
        assertThat(service.blockers(snapshot)).isEmpty();
    }
}

package com.chengukargbo.careeros.humanreview;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;

class HumanOwnedActionsTest {
    private final ObjectMapper mapper=new ObjectMapper();

    @Test void preservesArrayEntries(){
        assertThat(HumanFinalizationService.parseHumanOwnedActions(mapper,"[]")).isEmpty();
        assertThat(HumanFinalizationService.parseHumanOwnedActions(mapper,
            "[\"APPLICANT_LED\",\"Review, verify\",\"Say \\\"yes\\\"\"]"))
            .containsExactly("APPLICANT_LED","Review, verify","Say \"yes\"");
    }

    @Test void rejectsMalformedAndNonStringActions(){
        for(String value:new String[]{"[\"APPLICANT_LED\"", "{\"APPLICANT_LED\":true}", "[true]", "null"})
            assertThatThrownBy(()->HumanFinalizationService.parseHumanOwnedActions(mapper,value))
                .hasMessageContaining("invalid");
    }
}

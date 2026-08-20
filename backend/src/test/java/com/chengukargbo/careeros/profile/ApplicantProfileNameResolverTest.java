package com.chengukargbo.careeros.profile;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;

class ApplicantProfileNameResolverTest {
    @Test void composesTrimmedFirstAndLastNameWithoutPreferredNameSubstitution() {
        assertThat(ApplicantProfileNameResolver.fullName("  Ada ", " Lovelace  ")).isEqualTo("Ada Lovelace");
    }

    @Test void missingNamePartsProduceNoAuthority() {
        assertThat(ApplicantProfileNameResolver.fullName(null, "Lovelace")).isNull();
        assertThat(ApplicantProfileNameResolver.fullName("Ada", "  ")).isNull();
    }
}

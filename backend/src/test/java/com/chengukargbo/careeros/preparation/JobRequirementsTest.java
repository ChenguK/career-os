package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.jobs.RemoteType;
class JobRequirementsTest {
 @Test void explicitFiveDayOfficeRequirementIsRecognized(){assertThat(PreparationAuthorityService.officeRequirements("About us\nWe have global offices.\nIn-office availability: 5 days/week in our New York or San Francisco office.\nBenefits: in-office lunch reimbursement",RemoteType.UNKNOWN)).containsExactly("In-office availability: 5 days/week in our New York or San Francisco office.");}
 @Test void preferencesBenefitsAndOfficeLocationsAreNotHardRequirements(){assertThat(PreparationAuthorityService.officeRequirements("Preferred: onsite experience.\nRequired: prior onsite customer support experience.\nBachelor degree preferred.\nOptional office attendance.\nBenefits: in-office lunch reimbursement\nHeadquartered in New York with offices in SF",RemoteType.REMOTE)).isEmpty();}
 @Test void canonicalHybridOrOnsiteRequirementsRemainDistinctFromRemote(){assertThat(PreparationAuthorityService.officeRequirements(null,RemoteType.HYBRID)).hasSize(1);assertThat(PreparationAuthorityService.officeRequirements(null,RemoteType.ONSITE)).hasSize(1);assertThat(PreparationAuthorityService.officeRequirements(null,RemoteType.REMOTE)).isEmpty();}
}

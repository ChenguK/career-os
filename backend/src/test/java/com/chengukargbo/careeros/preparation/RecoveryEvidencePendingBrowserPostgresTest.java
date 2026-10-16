package com.chengukargbo.careeros.preparation;
import org.springframework.boot.test.context.SpringBootTest;
/** Separately configured independent review; applicant upload still never grants authority. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"careeros.reconciliation.reviewer-token=synthetic-test-only-independent-reviewer-176","careeros.reconciliation.reviewer-id=SYNTHETIC_REVIEWER"})
class RecoveryEvidencePendingBrowserPostgresTest extends RecoveryEvidenceBrowserPostgresTest {
 @Override String reviewMode(){return "pending";}
}

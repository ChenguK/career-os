package com.chengukargbo.careeros.reconciliation;
import static org.assertj.core.api.Assertions.*;
import static com.chengukargbo.careeros.reconciliation.HistoricalEvidencePolicy.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.time.OffsetDateTime;
class HistoricalEvidencePolicyTest {
 Verification trusted(){return new Verification(true,true,true,true,true,true,OffsetDateTime.now().minusDays(1),"Independently authenticated employer response correlated with the historical risk window");}
 @ParameterizedTest @EnumSource(Outcome.class) void applicantAssertionNeverClears(Outcome outcome){assertThat(assess(outcome,trusted(),false,false).outcome()).isEqualTo(Outcome.UNRESOLVED);}
 @ParameterizedTest @EnumSource(Outcome.class) void verifiedCategoriesRemainDistinct(Outcome outcome){assertThat(assess(outcome,trusted(),true,false).outcome()).isEqualTo(outcome);}
 @Test void conflictsRemainUnresolved(){assertThat(assess(Outcome.CONFIRMED_SUBMITTED,trusted(),true,true).outcome()).isEqualTo(Outcome.UNRESOLVED);}
 @Test void wrongIdentitiesOrUnverifiedScreenshotCannotClear(){for(int missing=0;missing<6;missing++){var v=new Verification(missing!=0,missing!=1,missing!=2,missing!=3,missing!=4,missing!=5,OffsetDateTime.now().minusDays(1),"Reviewed");assertThat(assess(Outcome.VERIFIED_NO_APPLICATION_CHANGING_EFFECT,v,true,false).outcome()).isEqualTo(Outcome.UNRESOLVED);}}
 @Test void missingDateOrMethodCannotClear(){assertThat(assess(Outcome.CONFIRMED_SUBMITTED,new Verification(true,true,true,true,true,true,null,""),true,false).outcome()).isEqualTo(Outcome.UNRESOLVED);}
}

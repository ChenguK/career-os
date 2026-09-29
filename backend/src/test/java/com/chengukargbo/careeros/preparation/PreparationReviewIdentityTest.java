package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.answers.AnswerType;

class PreparationReviewIdentityTest {
 @Test void everySupportedPreparedValueRetainsItsApprovedExecutionIdentity(){
  var plan=new ApprovedFieldPlan(null);var review=new PreparationReview(null,"a".repeat(64));
  var now=OffsetDateTime.now();
  var fields=new ApprovedFieldPlanItem[]{
   new ApprovedFieldPlanItem(plan,"id:text","email",AnswerType.TEXT,"person@example.test",null,null,ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL,1L,now,0),
   new ApprovedFieldPlanItem(plan,"id:boolean","consent",AnswerType.BOOLEAN,null,true,null,ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL,1L,now,1),
   new ApprovedFieldPlanItem(plan,"id:number","years",AnswerType.NUMBER,null,null,new BigDecimal("4"),ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL,1L,now,2),
   new ApprovedFieldPlanItem(plan,"id:provider-select",null,AnswerType.SINGLE_SELECT,"{\"externalOptionId\":\"option:yes\",\"value\":\"Yes\"}",null,null,ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL,1L,now,3)};
  for(var field:fields)review.addField(field,new FieldPreparationResult(field,FieldPreparationResult.Outcome.PREPARED,null,now));
  assertThat(review.getFields()).hasSize(4).allSatisfy(field->{assertThat(field.getReviewIdentity()).isNotBlank();assertThat(field.getProviderFieldId()).isNotBlank();});
  assertThat(review.getFields().getFirst().getIdentityKind()).isEqualTo(PreparationReviewField.IdentityKind.CANONICAL_KEY);
  assertThat(review.getFields().getLast()).satisfies(field->{assertThat(field.getIdentityKind()).isEqualTo(PreparationReviewField.IdentityKind.PROVIDER_EXTERNAL_ID);assertThat(field.getReviewIdentity()).isEqualTo("id:provider-select");assertThat(field.getCanonicalKey()).isNull();});
 }
}

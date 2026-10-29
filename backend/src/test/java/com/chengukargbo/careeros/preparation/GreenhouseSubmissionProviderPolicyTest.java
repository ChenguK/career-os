package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;

class GreenhouseSubmissionProviderPolicyTest {
 @Test void bindsOneSubmissionToTheHostedJob(){
  var target=mock(ApplicationFormTarget.class);when(target.getNormalizedFormUrl()).thenReturn("https://job-boards.greenhouse.io/acme/jobs/123");when(target.getExternalFormKey()).thenReturn("greenhouse:123");
  var context=new SubmissionProviderPolicy.Context(AtsType.GREENHOUSE,target,mock(FormObservationSnapshot.class));
  var policy=new GreenhouseSubmissionProviderPolicy();assertThat(policy.supports(context)).isTrue();assertThat(policy.authorize(context).maximumInteractions()).isEqualTo(1);
  assertThat(policy.authorize(context).providerActionIdentity()).isEqualTo("greenhouse:public-applicant-submit");
  when(target.getExternalFormKey()).thenReturn("greenhouse:124");assertThat(policy.supports(context)).isFalse();
 }
 @ParameterizedTest @ValueSource(strings={"http://job-boards.greenhouse.io/acme/jobs/123","https://user:password@job-boards.greenhouse.io/acme/jobs/123","https://job-boards.greenhouse.io:8443/acme/jobs/123","https://job-boards.greenhouse.io.evil.invalid/acme/jobs/123","https://job-boards.greenhouse.io/acme/jobs/123/confirmation","https://job-boards.greenhouse.io/acme"})
 void rejectsDestinationsOutsideTheHostedJobBoundary(String url){assertThat(GreenhouseSubmissionProviderPolicy.hosted(url,"greenhouse:123")).isFalse();}
 @Test void includesOnlyCorrectlyTypedResumeAndCoverFields(){
  var target=mock(ApplicationFormTarget.class);when(target.getNormalizedFormUrl()).thenReturn("https://job-boards.greenhouse.io/acme/jobs/123");when(target.getExternalFormKey()).thenReturn("greenhouse:123");
  var requirement=mock(ObservedMaterialRequirement.class);when(requirement.getExternalFieldId()).thenReturn("id:cover_letter");when(requirement.getMaterialType()).thenReturn(PreparationEnums.MaterialType.COVER_LETTER);
  var context=mock(MaterialUploadProviderPolicy.AuthorizationContext.class);when(context.atsType()).thenReturn(AtsType.GREENHOUSE);when(context.formTarget()).thenReturn(target);when(context.requirement()).thenReturn(requirement);
  var policy=new GreenhouseMaterialUploadProviderPolicy();assertThat(policy.supports(context)).isTrue();when(requirement.getMaterialType()).thenReturn(PreparationEnums.MaterialType.RESUME);assertThat(policy.supports(context)).isFalse();
 }
}

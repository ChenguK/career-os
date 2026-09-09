package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;

class MaterialUploadProviderPoliciesTest {
    @Test void genericHtmlAcceptsOnlyDeterministicNativeControlIdentitiesOnItsApprovedOrigin() {
        var policy = new GenericHtmlMaterialUploadProviderPolicy();
        var idContext = context(AtsType.UNKNOWN, "https://careers.example.test/jobs/42",
            "generic:careers.example.test:42", "id:resume-control");
        var nameContext = context(AtsType.CUSTOM, "https://careers.example.test/jobs/42",
            "generic:careers.example.test:42", "name:resume");

        assertThat(policy.supports(idContext)).isTrue();
        assertThat(policy.supports(nameContext)).isTrue();
        assertThat(policy.authorize(idContext).provider()).isEqualTo("GENERIC_HTML");
        assertThat(policy.authorize(idContext).externalId()).isEqualTo("id:resume-control");
        assertThat(policy.supports(context(AtsType.UNKNOWN, "https://careers.example.test/jobs/42",
            "generic:careers.example.test:42", "resume-control"))).isFalse();
        assertThat(policy.supports(context(AtsType.UNKNOWN, "https://careers.example.test/jobs/42",
            "generic:careers.example.test:42", "label:Resume"))).isFalse();

        var authorization = mock(MaterialUploadAuthorization.class);
        when(authorization.getFormNormalizedUrl()).thenReturn("https://careers.example.test/jobs/42");
        policy.validateMutationObservation(authorization, "careers.example.test", "/api/draft");
        assertThatThrownBy(() -> policy.validateMutationObservation(
            authorization, "uploads.other.test", "/api/draft")).hasMessageContaining("boundary");
    }

    @Test void ashbySpecificControlAndPathRulesRemainInsideTheAshbyPolicy() {
        var policy = new AshbyMaterialUploadProviderPolicy();
        var supported = context(AtsType.ASHBY, "https://jobs.ashbyhq.com/acme/role",
            "ashby:acme:role", "_systemfield_resume");
        assertThat(policy.supports(supported)).isTrue();
        assertThat(policy.authorize(supported).provider()).isEqualTo("ASHBY");
        assertThatThrownBy(() -> policy.authorize(context(AtsType.ASHBY,
            "https://jobs.ashbyhq.com/acme/role", "ashby:acme:role", "resume-native")))
            .hasMessageContaining("unsupported");

        var authorization = mock(MaterialUploadAuthorization.class);
        policy.validateMutationObservation(authorization, "api.ashbyhq.com", "/candidate/:id");
        assertThatThrownBy(() -> policy.validateMutationObservation(
            authorization, "uploads.example.test", "/candidate/:id")).hasMessageContaining("boundary");
        assertThatThrownBy(() -> policy.validateMutationObservation(
            authorization, "jobs.ashbyhq.com", "/resume/upload/:id")).hasMessageContaining("boundary");
    }

    private MaterialUploadProviderPolicy.AuthorizationContext context(AtsType type, String url,
        String formKey, String externalId) {
        var target = mock(ApplicationFormTarget.class);
        when(target.getNormalizedFormUrl()).thenReturn(url);
        when(target.getExternalFormKey()).thenReturn(formKey);
        var requirement = mock(ObservedMaterialRequirement.class);
        when(requirement.getExternalFieldId()).thenReturn(externalId);
        when(requirement.getMaterialType()).thenReturn(externalId.toLowerCase().contains("cover")
            ? PreparationEnums.MaterialType.COVER_LETTER : PreparationEnums.MaterialType.RESUME);
        return new MaterialUploadProviderPolicy.AuthorizationContext(type, target,
            mock(FormObservationSnapshot.class), requirement, mock(PreparationApprovalItem.class));
    }
}

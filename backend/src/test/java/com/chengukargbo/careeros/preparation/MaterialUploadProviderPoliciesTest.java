package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;

class MaterialUploadProviderPoliciesTest {
    private static final String CORPORATE_ID="11111111-2222-3333-4444-555555555555";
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

    @Test void corporateToolsUnknownIdentitySelectsOneFieldScopedSingleFilePolicy() {
        var corporate=new CorporateToolsMaterialUploadProviderPolicy();
        var registry=new MaterialUploadProviderPolicyRegistry(List.of(new AshbyMaterialUploadProviderPolicy(),
            new GreenhouseMaterialUploadProviderPolicy(),corporate,new GenericHtmlMaterialUploadProviderPolicy()));
        var context=context(AtsType.UNKNOWN,"https://www.corporatetools.com/jobs/apply/?id="+CORPORATE_ID,
            "corporate-tools:application:"+CORPORATE_ID,"id:jobs-app-field-cover_letter");

        var authorized=registry.authorize(context);

        assertThat(authorized.provider()).isEqualTo("CORPORATE_TOOLS");
        assertThat(authorized.capability()).isEqualTo("SINGLE_FILE_UPLOAD");
        assertThat(authorized.externalId()).isEqualTo("id:jobs-app-field-cover_letter");
        assertThat(authorized.expectedControlType()).isEqualTo("FILE");
        assertThat(authorized.maximumInteractions()).isEqualTo(1);
        assertThat(registry.require("CORPORATE_TOOLS")).isSameAs(corporate);
    }

    @Test void corporateToolsRequiresExactApplicationIdentityAndApprovedCoverLetterControl() {
        var policy=new CorporateToolsMaterialUploadProviderPolicy();
        String url="https://www.corporatetools.com/jobs/apply/?id="+CORPORATE_ID;
        assertThat(policy.supports(context(AtsType.UNKNOWN,url,"corporate-tools:application:"+CORPORATE_ID,
            "id:jobs-app-field-cover_letter"))).isTrue();
        assertThat(policy.supports(context(AtsType.UNKNOWN,url,"generic:"+CORPORATE_ID,
            "id:jobs-app-field-cover_letter"))).isFalse();
        assertThat(policy.supports(context(AtsType.UNKNOWN,url,"ashby:application:"+CORPORATE_ID,
            "id:jobs-app-field-cover_letter"))).isFalse();
        assertThat(policy.supports(context(AtsType.UNKNOWN,url,"corporate-tools:job:"+CORPORATE_ID,
            "id:jobs-app-field-cover_letter"))).isFalse();
        assertThat(policy.supports(context(AtsType.UNKNOWN,url,"corporate-tools:application:not-a-uuid",
            "id:jobs-app-field-cover_letter"))).isFalse();
        assertThat(policy.supports(context(AtsType.UNKNOWN,url,null,
            "id:jobs-app-field-cover_letter"))).isFalse();
        assertThat(policy.supports(context(AtsType.UNKNOWN,url,"corporate-tools:application:aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
            "id:jobs-app-field-cover_letter"))).isFalse();
        assertThat(policy.supports(context(AtsType.UNKNOWN,url,"corporate-tools:application:"+CORPORATE_ID,
            "id:jobs-app-field-resume"))).isFalse();
        assertThat(policy.supports(context(AtsType.UNKNOWN,url,"corporate-tools:application:"+CORPORATE_ID,
            "id:jobs-app-field-other_file"))).isFalse();
        assertThat(policy.supports(context(AtsType.UNKNOWN,url,"corporate-tools:application:"+CORPORATE_ID,
            "id:jobs-app-field-cover_letter","id:jobs-app-field-other_file"))).isFalse();
        assertThat(policy.supports(context(AtsType.CUSTOM,url,"corporate-tools:application:"+CORPORATE_ID,
            "id:jobs-app-field-cover_letter"))).isFalse();
        assertThat(policy.supports(context(AtsType.UNKNOWN,"https://corporatetools.com/jobs/apply/?id="+CORPORATE_ID,
            "corporate-tools:application:"+CORPORATE_ID,"id:jobs-app-field-cover_letter"))).isFalse();
    }

    @Test void registryPreservesGenericGreenhouseAndRejectsArbitraryUnknownIdentities() {
        var registry=new MaterialUploadProviderPolicyRegistry(List.of(new AshbyMaterialUploadProviderPolicy(),
            new GreenhouseMaterialUploadProviderPolicy(),new CorporateToolsMaterialUploadProviderPolicy(),
            new GenericHtmlMaterialUploadProviderPolicy()));
        assertThat(registry.authorize(context(AtsType.UNKNOWN,"https://careers.example.test/jobs/42",
            "generic:careers.example.test:42","id:resume-control")).provider()).isEqualTo("GENERIC_HTML");
        assertThat(registry.authorize(context(AtsType.GREENHOUSE,"https://boards.greenhouse.io/acme/jobs/42",
            "greenhouse:acme:42","name:resume")).provider()).isEqualTo("GREENHOUSE");
        assertThatThrownBy(()->registry.authorize(context(AtsType.UNKNOWN,"https://careers.example.test/jobs/42",
            "other:careers.example.test:42","id:resume-control"))).hasMessageContaining("does not support");
    }

    @Test void corporateToolsMutationEvidenceRemainsBoundToTheAuthorizedFormPath() {
        var policy=new CorporateToolsMaterialUploadProviderPolicy();
        var authorization=mock(MaterialUploadAuthorization.class);
        when(authorization.getFormNormalizedUrl()).thenReturn(
            "https://www.corporatetools.com/jobs/apply/?id="+CORPORATE_ID);
        policy.validateMutationObservation(authorization,"www.corporatetools.com","/jobs/apply/");
        assertThatThrownBy(()->policy.validateMutationObservation(authorization,
            "uploads.example.test","/jobs/apply/")).hasMessageContaining("boundary");
        assertThatThrownBy(()->policy.validateMutationObservation(authorization,
            "www.corporatetools.com","/wp-json/upload")).hasMessageContaining("boundary");
    }

    private MaterialUploadProviderPolicy.AuthorizationContext context(AtsType type, String url,
        String formKey, String externalId) {
        return context(type,url,formKey,externalId,externalId);
    }

    private MaterialUploadProviderPolicy.AuthorizationContext context(AtsType type,String url,
        String formKey,String externalId,String approvalExternalId){
        var target = mock(ApplicationFormTarget.class);
        when(target.getNormalizedFormUrl()).thenReturn(url);
        when(target.getExternalFormKey()).thenReturn(formKey);
        var requirement = mock(ObservedMaterialRequirement.class);
        when(requirement.getExternalFieldId()).thenReturn(externalId);
        when(requirement.getMaterialType()).thenReturn(externalId.toLowerCase().contains("cover")
            ? PreparationEnums.MaterialType.COVER_LETTER : PreparationEnums.MaterialType.RESUME);
        var approvalItem=mock(PreparationApprovalItem.class);
        when(approvalItem.getExternalId()).thenReturn(approvalExternalId);
        return new MaterialUploadProviderPolicy.AuthorizationContext(type, target,
            mock(FormObservationSnapshot.class), requirement, approvalItem);
    }
}

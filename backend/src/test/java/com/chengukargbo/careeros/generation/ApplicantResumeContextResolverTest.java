package com.chengukargbo.careeros.generation;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.util.Optional;import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.Application;import com.chengukargbo.careeros.materials.CareerMaterial;
import com.chengukargbo.careeros.profile.*;import com.chengukargbo.careeros.common.exception.BusinessValidationException;
class ApplicantResumeContextResolverTest{
 private ApplicantProfile profile(){var p=mock(ApplicantProfile.class);when(p.isVerified()).thenReturn(true);when(p.getId()).thenReturn(1L);return p;}
 private ApplicantResumeContextResolver resolver(ApplicantProfile p){var profiles=mock(ApplicantProfileRepository.class);when(profiles.findByProfileKey("PRIMARY")).thenReturn(Optional.of(p));return new ApplicantResumeContextResolver(profiles);}
 private CareerMaterial material(ApplicantProfile p){var m=mock(CareerMaterial.class);when(m.isActive()).thenReturn(true);when(m.getMaterialType()).thenReturn(CareerMaterial.MaterialType.RESUME);when(m.getContentSha256()).thenReturn("a".repeat(64));when(m.getApplicantProfile()).thenReturn(p);return m;}
 @Test void profileDefaultDoesNotRequireProviderResumeControlOrApplicationUploadSelection(){var p=profile();var m=material(p);when(p.getDefaultResumeMaterial()).thenReturn(m);var app=mock(Application.class);assertThat(resolver(p).resolve(app)).isSameAs(m);verify(app).getResumeMaterial();verifyNoMoreInteractions(app);}
 @Test void explicitApplicationSelectionPrecedesDefault(){var p=profile();var selected=material(p);var app=mock(Application.class);when(app.getResumeMaterial()).thenReturn(selected);assertThat(resolver(p).resolve(app)).isSameAs(selected);verify(p,never()).getDefaultResumeMaterial();}
 @Test void missingDefaultFailsClosedRatherThanChoosingFirstMaterial(){var p=profile();assertThatThrownBy(()->resolver(p).resolve(mock(Application.class))).isInstanceOf(BusinessValidationException.class).hasMessageContaining("profile-default");}
 @Test void changingDefaultDoesNotReusePreviouslyResolvedMaterial(){var p=profile();var old=material(p);var replacement=material(p);var resolver=resolver(p);var app=mock(Application.class);when(p.getDefaultResumeMaterial()).thenReturn(old);assertThat(resolver.resolve(app)).isSameAs(old);when(p.getDefaultResumeMaterial()).thenReturn(replacement);assertThat(resolver.resolve(app)).isSameAs(replacement);}
 @Test void inactiveSelectionCannotSilentlyFallBack(){var p=profile();var selected=material(p);when(selected.isActive()).thenReturn(false);var app=mock(Application.class);when(app.getResumeMaterial()).thenReturn(selected);assertThatThrownBy(()->resolver(p).resolve(app)).isInstanceOf(BusinessValidationException.class);verify(p,never()).getDefaultResumeMaterial();}
 @Test void foreignOwnershipFailsClosed(){var p=profile();var foreign=mock(ApplicantProfile.class);when(foreign.getId()).thenReturn(2L);var m=material(p);when(m.getApplicantProfile()).thenReturn(foreign);when(p.getDefaultResumeMaterial()).thenReturn(m);assertThatThrownBy(()->resolver(p).resolve(mock(Application.class))).isInstanceOf(BusinessValidationException.class).hasMessageContaining("belong");}
}

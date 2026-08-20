package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.answers.ApprovedAnswerService;
import com.chengukargbo.careeros.answers.dto.ApprovedAnswerResponse;
import com.chengukargbo.careeros.profile.*;
import com.chengukargbo.careeros.jobs.RemoteType;

class PreparationAuthorityServiceTest {
    private final ApplicantProfileRepository profiles=mock(ApplicantProfileRepository.class);private final ApprovedAnswerService answers=mock(ApprovedAnswerService.class);private final PreparationAuthorityService service=new PreparationAuthorityService(profiles,answers);
    @Test void fullNameRequiresBothPartsAndCurrentProfileVerification(){ApplicantProfile profile=profile(" Ada "," Lovelace ");profile.verify();when(profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)).thenReturn(Optional.of(profile));assertThat(service.resolve("full_name")).satisfies(a->{assertThat(a.available()).isTrue();assertThat(a.source()).isEqualTo(PreparationAuthorityService.Source.DERIVED_VERIFIED_VALUE);assertThat(a.safeValue()).isEqualTo("Ada Lovelace");});profile.update("Ada","Lovelace",null,"changed@example.com",null,null,null,null,null,null,null,null,null,RemoteType.UNKNOWN,null,"USD",null,null);assertThat(service.resolve("full_name").available()).isFalse();}
    @Test void missingNamePartIsNeverAuthority(){ApplicantProfile profile=profile("Ada"," ");profile.verify();when(profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)).thenReturn(Optional.of(profile));assertThat(service.resolve("full_name").available()).isFalse();}
    @Test void effectiveApprovedAnswerIsUsedWithoutInference(){ApprovedAnswerResponse answer=mock(ApprovedAnswerResponse.class);when(answer.canonicalKey()).thenReturn("years_experience");when(answer.effectiveReusable()).thenReturn(true);when(answer.resolvedTextValue()).thenReturn("8");when(answers.findAll()).thenReturn(List.of(answer));assertThat(service.resolve("years_experience")).satisfies(a->{assertThat(a.available()).isTrue();assertThat(a.source()).isEqualTo(PreparationAuthorityService.Source.APPROVED_ANSWER);assertThat(a.safeValue()).isEqualTo("8");});assertThat(service.resolve("work_authorization").available()).isFalse();}
    private ApplicantProfile profile(String first,String last){return new ApplicantProfile(first,last,null,"ada@example.com",null,null,null,null,null,null,null,null,null,RemoteType.UNKNOWN,null,"USD",null,null);}
}

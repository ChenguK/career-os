package com.chengukargbo.careeros.materials;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.springframework.test.util.ReflectionTestUtils;
import com.chengukargbo.careeros.materials.CareerMaterial.MaterialType;
import com.chengukargbo.careeros.materials.HistoricalMaterialDigestDtos.*;
import com.chengukargbo.careeros.profile.*;

@ExtendWith(org.mockito.junit.jupiter.MockitoExtension.class)
class HistoricalMaterialDigestVerificationServiceTest {
    private static final String KEY="123e4567-e89b-12d3-a456-426614174000";
    private static final OffsetDateTime VERSION=OffsetDateTime.parse("2026-08-20T12:00:00Z");
    @Mock CareerMaterialRepository materials;@Mock ApplicantProfileRepository profiles;
    @Mock CareerMaterialStorage storage;@Mock MaterialContentVerificationService contentVerification;
    @InjectMocks HistoricalMaterialDigestVerificationService service;
    ApplicantProfile profile;

    @BeforeEach void setup(){profile=new ApplicantProfile("Ada","Lovelace",null,"ada@example.test",null,
        null,null,null,null,null,null,null,null,com.chengukargbo.careeros.jobs.RemoteType.UNKNOWN,
        null,"USD",null,null);ReflectionTestUtils.setField(profile,"id",3L);
        when(profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)).thenReturn(Optional.of(profile));}

    @Test void backfillsDeterministicLowercaseDigestWithoutChangingLogicalVersion() throws Exception {
        byte[] bytes="historical resume bytes".getBytes(StandardCharsets.UTF_8);
        CareerMaterial before=material(bytes,null,true,VERSION);CareerMaterial after=material(bytes,sha(bytes),true,VERSION);
        when(materials.findById(8L)).thenReturn(Optional.of(before),Optional.of(after));
        when(storage.read(KEY)).thenReturn(stored(bytes));when(materials.backfillContentSha256(anyLong(),anyString(),anyString(),anyString(),anyLong(),any())).thenReturn(1);
        VerifyResponse result=service.verify(8L,request(bytes.length));
        assertThat(result.result()).isEqualTo(VerificationResult.BACKFILLED);
        assertThat(result.contentSha256()).isEqualTo(sha(bytes)).matches("[0-9a-f]{64}");
        assertThat(result.materialUpdatedAt()).isEqualTo(VERSION);
        verify(materials).backfillContentSha256(8L,sha(bytes),"RESUME",KEY,bytes.length,VERSION);
    }

    @Test void repeatedOrExistingMatchingVerificationIsUnchanged() throws Exception {
        byte[] bytes="same bytes".getBytes(StandardCharsets.UTF_8);CareerMaterial existing=material(bytes,sha(bytes),true,VERSION);
        when(materials.findById(8L)).thenReturn(Optional.of(existing));when(storage.read(KEY)).thenAnswer(ignored->stored(bytes));
        assertThat(service.verify(8L,request(bytes.length)).result()).isEqualTo(VerificationResult.VERIFIED_UNCHANGED);
        assertThat(service.verify(8L,request(bytes.length)).result()).isEqualTo(VerificationResult.VERIFIED_UNCHANGED);
        verify(materials,never()).backfillContentSha256(anyLong(),anyString(),anyString(),anyString(),anyLong(),any());
    }

    @Test void sameSizeDifferentBytesFailsWithoutOverwritingDigest() throws Exception {
        byte[] approved="resume-A".getBytes();byte[] changed="resume-B".getBytes();
        when(materials.findById(8L)).thenReturn(Optional.of(material(approved,sha(approved),true,VERSION)));
        when(storage.read(KEY)).thenReturn(stored(changed));
        assertThatThrownBy(()->service.verify(8L,request(approved.length))).hasMessage("Stored material content does not match its verified digest");
        verify(materials,never()).backfillContentSha256(anyLong(),anyString(),anyString(),anyString(),anyLong(),any());
    }

    @Test void missingStorageAndSizeMismatchFailClosedWithoutPrivateDetails() throws Exception {
        byte[] bytes="resume".getBytes();CareerMaterial material=material(bytes,null,true,VERSION);
        when(materials.findById(8L)).thenReturn(Optional.of(material));when(storage.read(KEY)).thenThrow(new java.nio.file.NoSuchFileException("/private/resume.pdf"));
        assertThatThrownBy(()->service.verify(8L,request(bytes.length))).hasMessage("Stored material is unavailable")
            .hasMessageNotContaining("/private").hasMessageNotContaining("resume.pdf");
        reset(storage);when(materials.findById(8L)).thenReturn(Optional.of(material));
        when(storage.read(KEY)).thenReturn(new CareerMaterialStorage.StoredMaterial(new ByteArrayInputStream("short".getBytes()),bytes.length));
        assertThatThrownBy(()->service.verify(8L,request(bytes.length))).hasMessageContaining("size does not match");
    }

    @Test void inactiveWrongTypeStorageSizeAndVersionFailBeforeReadingBytes() {
        byte[] bytes="resume".getBytes();
        assertPreflightFailure(material(bytes,null,false,VERSION),request(bytes.length),"inactive");
        CareerMaterial current=material(bytes,null,true,VERSION);
        assertPreflightFailure(current,new VerifyRequest(null,HistoricalMaterialDigestVerificationService.versionIdentity(current),(long)bytes.length,VERSION),"type does not match");
        assertPreflightFailure(current,new VerifyRequest(MaterialType.RESUME,"f".repeat(64),(long)bytes.length,VERSION),"storage/version identity");
        assertPreflightFailure(current,new VerifyRequest(MaterialType.RESUME,HistoricalMaterialDigestVerificationService.versionIdentity(current),(long)bytes.length+1,VERSION),"size does not match");
        assertPreflightFailure(current,new VerifyRequest(MaterialType.RESUME,HistoricalMaterialDigestVerificationService.versionIdentity(current),(long)bytes.length,VERSION.plusSeconds(1)),"version identity");
        verifyNoInteractions(storage);
    }

    @Test void emptyHistoricalMaterialIsRejectedWithoutReadingOrParsingContent() {
        CareerMaterial empty=material(new byte[0],null,true,VERSION);
        assertPreflightFailure(empty,new VerifyRequest(MaterialType.RESUME,HistoricalMaterialDigestVerificationService.versionIdentity(empty),1L,VERSION),"size does not match");
        verifyNoInteractions(storage);
    }

    @Test void readModelReturnsOpaqueVersionIdentityAndDigestStateWithoutReadingMissingDigest() {
        byte[] bytes="resume".getBytes();CareerMaterial material=material(bytes,null,true,VERSION);
        when(materials.findById(8L)).thenReturn(Optional.of(material));
        StatusResponse result=service.status(8L);
        assertThat(result.status()).isEqualTo(MaterialContentVerificationService.Status.DIGEST_MISSING);
        assertThat(result.versionIdentity()).matches("[0-9a-f]{64}").doesNotContain(KEY);
        verifyNoInteractions(storage,contentVerification);
    }

    private void assertPreflightFailure(CareerMaterial material,VerifyRequest request,String message){
        when(materials.findById(8L)).thenReturn(Optional.of(material));
        assertThatThrownBy(()->service.verify(8L,request)).hasMessageContaining(message);
    }
    private VerifyRequest request(long size){CareerMaterial identity=material(new byte[(int)size],null,true,VERSION);return new VerifyRequest(MaterialType.RESUME,HistoricalMaterialDigestVerificationService.versionIdentity(identity),size,VERSION);}
    private CareerMaterialStorage.StoredMaterial stored(byte[] bytes){return new CareerMaterialStorage.StoredMaterial(new ByteArrayInputStream(bytes),bytes.length);}
    private CareerMaterial material(byte[] bytes,String digest,boolean active,OffsetDateTime updatedAt){CareerMaterial m=new CareerMaterial(profile,"Resume","resume.pdf",KEY,"application/pdf",bytes.length,digest,null,null,null,"v1");ReflectionTestUtils.setField(m,"id",8L);ReflectionTestUtils.setField(m,"active",active);ReflectionTestUtils.setField(m,"createdAt",updatedAt.minusDays(1));ReflectionTestUtils.setField(m,"updatedAt",updatedAt);return m;}
    private String sha(byte[] bytes)throws Exception{return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}

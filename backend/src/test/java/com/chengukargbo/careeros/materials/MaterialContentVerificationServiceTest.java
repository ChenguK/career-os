package com.chengukargbo.careeros.materials;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import com.chengukargbo.careeros.jobs.RemoteType;
import com.chengukargbo.careeros.profile.ApplicantProfile;

@ExtendWith(MockitoExtension.class)
class MaterialContentVerificationServiceTest {
    @Test void invalidStorageIdentityFailsClosedInsteadOfMisreportingADigestAlgorithmFailure() throws Exception {byte[] bytes="resume".getBytes();var material=material(bytes,sha(bytes),true);when(materials.findById(1L)).thenReturn(Optional.of(material));when(storage.read(material.getStorageKey())).thenThrow(new IllegalArgumentException("Invalid material storage key"));assertThat(service.verify(expected(material)).status()).isEqualTo(MaterialContentVerificationService.Status.STORAGE_ERROR);}
    @Mock CareerMaterialRepository materials; @Mock CareerMaterialStorage storage;
    @InjectMocks MaterialContentVerificationService service;
    @Test void verifiesActualBytesAndDeterministicDigest() throws Exception {
        byte[] bytes="verified resume".getBytes();CareerMaterial material=material(bytes,sha(bytes),true);
        when(materials.findById(1L)).thenReturn(Optional.of(material));
        when(storage.read(material.getStorageKey())).thenReturn(stored(bytes));
        assertThat(service.verify(expected(material)).status()).isEqualTo(MaterialContentVerificationService.Status.VERIFIED);
        assertThat(sha(bytes)).isEqualTo(sha(bytes));
    }
    @Test void detectsSameSizeDifferentBytes(){byte[] approved="same-size-a".getBytes();byte[] changed="same-size-b".getBytes();
        CareerMaterial material=material(approved,sha(approved),true);when(materials.findById(1L)).thenReturn(Optional.of(material));
        try{when(storage.read(material.getStorageKey())).thenReturn(stored(changed));}catch(IOException ex){throw new UncheckedIOException(ex);}
        assertThat(service.verify(expected(material)).status()).isEqualTo(MaterialContentVerificationService.Status.DIGEST_MISMATCH);
        assertThat(sha(approved)).isNotEqualTo(sha(changed));}
    @Test void refusesHistoricalMissingDigest(){CareerMaterial material=material("resume".getBytes(),null,true);
        when(materials.findById(1L)).thenReturn(Optional.of(material));
        assertThat(service.verify(new MaterialContentVerificationService.Expected(1L,material.getStorageKey(),material.getFileSize(),"a".repeat(64))).status())
            .isEqualTo(MaterialContentVerificationService.Status.DIGEST_MISSING);verifyNoInteractions(storage);}
    @Test void reportsSizeMismatchAndStorageMissing() throws Exception {byte[] bytes="resume".getBytes();CareerMaterial material=material(bytes,sha(bytes),true);
        when(materials.findById(1L)).thenReturn(Optional.of(material));
        when(storage.read(material.getStorageKey())).thenReturn(new CareerMaterialStorage.StoredMaterial(new ByteArrayInputStream(bytes),bytes.length+1));
        assertThat(service.verify(expected(material)).status()).isEqualTo(MaterialContentVerificationService.Status.SIZE_MISMATCH);
        when(storage.read(material.getStorageKey())).thenThrow(new java.nio.file.NoSuchFileException("sanitized"));
        assertThat(service.verify(expected(material)).status()).isEqualTo(MaterialContentVerificationService.Status.STORAGE_MISSING);}
    private MaterialContentVerificationService.Expected expected(CareerMaterial m){return new MaterialContentVerificationService.Expected(1L,m.getStorageKey(),m.getFileSize(),m.getContentSha256());}
    private CareerMaterialStorage.StoredMaterial stored(byte[] b){return new CareerMaterialStorage.StoredMaterial(new ByteArrayInputStream(b),b.length);}
    private CareerMaterial material(byte[] bytes,String digest,boolean active){ApplicantProfile p=new ApplicantProfile("Ada","Lovelace",null,"a@b.test",null,null,null,null,null,null,null,null,null,RemoteType.UNKNOWN,null,"USD",null,null);ReflectionTestUtils.setField(p,"id",2L);CareerMaterial m=new CareerMaterial(p,"Resume","resume.pdf","123e4567-e89b-12d3-a456-426614174000","application/pdf",bytes.length,digest,null,null,null,null);ReflectionTestUtils.setField(m,"id",1L);ReflectionTestUtils.setField(m,"active",active);return m;}
    private String sha(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception ex){throw new IllegalStateException(ex);}}
}

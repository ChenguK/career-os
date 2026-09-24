package com.chengukargbo.careeros.materials;

import java.io.*;import java.security.MessageDigest;import java.time.OffsetDateTime;import java.util.*;
import org.apache.pdfbox.Loader;import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;import org.springframework.web.multipart.MultipartFile;
import com.chengukargbo.careeros.applications.*;import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.LocalPreparationPlanRepository;import com.chengukargbo.careeros.profile.*;import tools.jackson.databind.ObjectMapper;

@Service @Transactional
public class HumanCoverLetterService {
 public static final long MAXIMUM_BYTES=5_242_880L;
 public record Result(Long materialId,String filename,String mimeType,long bytes,String sha256,String artifactScope,String planFingerprint){}
 private final CareerMaterialRepository materials;private final ApplicantProfileRepository profiles;private final ApplicationRepository applications;
 private final CareerMaterialStorage storage;private final LocalPreparationPlanRepository plans;private final ObjectMapper json;
 public HumanCoverLetterService(CareerMaterialRepository m,ApplicantProfileRepository p,ApplicationRepository a,CareerMaterialStorage s,LocalPreparationPlanRepository plans,ObjectMapper json){materials=m;profiles=p;applications=a;storage=s;this.plans=plans;this.json=json;}
 public Result save(Long applicationId,MultipartFile file){if(file==null||file.isEmpty())throw invalid("Human-authored cover letter PDF is required");if(file.getSize()>MAXIMUM_BYTES)throw invalid("Cover letter exceeds the 5,242,880 byte provider limit");String name=sanitize(file.getOriginalFilename());if(!name.toLowerCase(Locale.ROOT).endsWith(".pdf")||!"application/pdf".equalsIgnoreCase(Objects.toString(file.getContentType(),"")))throw invalid("Cover letter must be an application/pdf file");
  byte[] bytes;try{bytes=file.getBytes();}catch(IOException e){throw invalid("Cover letter could not be read");}if(bytes.length>MAXIMUM_BYTES)throw invalid("Cover letter exceeds the 5,242,880 byte provider limit");
  try(var document=Loader.loadPDF(bytes)){if(document.getNumberOfPages()<1)throw invalid("Cover letter PDF has no pages");String text=new PDFTextStripper().getText(document);if(text==null||text.trim().length()<20)throw invalid("Cover letter PDF must contain searchable text");}catch(BusinessValidationException e){throw e;}catch(Exception e){throw invalid("Cover letter must be a valid readable PDF");}
  var app=applications.findById(applicationId).orElseThrow(()->invalid("Application not found"));var profile=profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElseThrow(()->invalid("Applicant Profile is required"));if(!profile.isVerified())throw invalid("Verified Applicant Profile authority is required");var plan=plans.findFirstByApplicationIdOrderByIdDesc(applicationId).orElseThrow(()->invalid("Immutable local preparation plan is required"));String digest=sha(bytes),key=null;
  try{key=storage.store(new ByteArrayInputStream(bytes));for(var current:materials.findByApplication_IdAndMaterialTypeOrderByGenerationVersionDescIdDesc(applicationId,CareerMaterial.MaterialType.COVER_LETTER))if(current.isActive())current.deactivate();String lineage=json.writeValueAsString(Map.of("applicationId",applicationId,"snapshotId",plan.getSnapshotId(),"localPlanFingerprint",plan.getFingerprint(),"authorship","USER","originalFilename",name,"mimeType","application/pdf","sha256",digest,"bytes",bytes.length,"capturedAt",OffsetDateTime.now().toString()));var saved=materials.saveAndFlush(CareerMaterial.humanCoverLetter(profile,app,name,key,bytes,digest,lineage));return new Result(saved.getId(),name,"application/pdf",bytes.length,digest,saved.getArtifactScope(),plan.getFingerprint());}catch(Exception e){if(key!=null)try{storage.delete(key);}catch(IOException ignored){}if(e instanceof BusinessValidationException b)throw b;throw invalid("Cover letter could not be stored");}
 }
 private static String sanitize(String raw){String value=Objects.toString(raw,"cover-letter.pdf").replaceAll("[\\/\\r\\n]","_").trim();return value.isBlank()?"cover-letter.pdf":value.substring(0,Math.min(255,value.length()));}
 private static String sha(byte[] b){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}catch(Exception e){throw new IllegalStateException(e);}}
 private static BusinessValidationException invalid(String message){return new BusinessValidationException(message);}
}

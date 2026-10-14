package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.*;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.jobs.JobOpportunity;
import com.chengukargbo.careeros.companies.Company;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService;

class ProviderUploadReadinessServiceTest {
 ApplicationRepository applications=mock(ApplicationRepository.class);
 PreparationApprovalRepository approvals=mock(PreparationApprovalRepository.class);
 PreparationApprovalService status=mock(PreparationApprovalService.class);
 CareerMaterialRepository materials=mock(CareerMaterialRepository.class);
 MaterialContentVerificationService verification=mock(MaterialContentVerificationService.class);
 ApplicationCoverLetterSelectionService covers=mock(ApplicationCoverLetterSelectionService.class);
 MaterialUploadAuthorizationService uploads=mock(MaterialUploadAuthorizationService.class);
 ProviderUploadReadinessService service=new ProviderUploadReadinessService(applications,approvals,status,materials,verification,covers,uploads);
 Application application=mock(Application.class);PreparationApproval approval=mock(PreparationApproval.class);
 @BeforeEach void setup(){var job=mock(JobOpportunity.class);var company=mock(Company.class);
  when(applications.findById(9L)).thenReturn(Optional.of(application));when(application.getJobOpportunity()).thenReturn(job);
  when(job.getCompany()).thenReturn(company);when(company.getName()).thenReturn("Fixture Employer");
  when(approvals.findFirstByApplicationIdOrderByVersionNumberDescIdDesc(9L)).thenReturn(Optional.empty());
  var eligibility=mock(ResumeUploadAuthorizationDtos.Eligibility.class);when(eligibility.reasonCode()).thenReturn("AUTOMATION_PERMISSION");when(uploads.eligibility(9L)).thenReturn(eligibility);
 }
 @Test void missingApprovalCannotAuthorizeOrCreateAnything(){var value=service.get(9L);assertThat(value.canAuthorize()).isFalse();assertThat(value.documents()).isEmpty();assertThat(value.blockers()).extracting(ProviderUploadReadinessService.Blocker::code).contains("PREPARATION_APPROVAL_MISSING","UPLOAD_SCOPE_EMPTY","SCOPED_UPLOAD_DISPATCH_UNAVAILABLE");verify(uploads).eligibility(9L);verifyNoMoreInteractions(uploads);verifyNoInteractions(materials,verification,covers);}
 @Test void missingApplicationDoesNotDiscloseAnotherScope(){assertThatThrownBy(()->service.get(77L)).hasMessage("Application not found");verifyNoInteractions(uploads,approvals);}
 @Test void exactCurrentResumeIsDisclosedWithoutAuthority(){var material=mock(CareerMaterial.class);var item=mock(PreparationApprovalItem.class);
  var session=mock(ApplicationPreparationSession.class);var target=mock(ApplicationFormTarget.class);
  when(approvals.findFirstByApplicationIdOrderByVersionNumberDescIdDesc(9L)).thenReturn(Optional.of(approval));
  when(approval.getId()).thenReturn(42L);when(approval.getSession()).thenReturn(session);when(session.getFormTarget()).thenReturn(target);
  when(target.getNormalizedFormUrl()).thenReturn("https://fixture.example/employer/job");when(approval.getItems()).thenReturn(List.of(item));
  var current=mock(PreparationApprovalDtos.Response.class);when(current.status()).thenReturn(PreparationApprovalDtos.Status.CURRENT);when(status.status(9L)).thenReturn(current);
  when(item.getItemKind()).thenReturn("UPLOAD");when(item.getMaterialId()).thenReturn(66L);when(item.getMaterialType()).thenReturn("RESUME");
  when(item.isRequired()).thenReturn(true);
  when(materials.findById(66L)).thenReturn(Optional.of(material));when(application.getResumeMaterial()).thenReturn(material);
  when(material.getId()).thenReturn(66L);when(material.isActive()).thenReturn(true);when(material.getStorageKey()).thenReturn("stored");when(item.getMaterialStorageKey()).thenReturn("stored");
  when(material.getFileSize()).thenReturn(13L);when(item.getMaterialFileSize()).thenReturn(13L);var now=java.time.OffsetDateTime.now();when(material.getUpdatedAt()).thenReturn(now);when(item.getMaterialUpdatedAt()).thenReturn(now);
  when(material.getOriginalFilename()).thenReturn("Actual Resume.docx");when(material.getContentSha256()).thenReturn("a".repeat(64));when(verification.verify(any())).thenReturn(new MaterialContentVerificationService.Result(MaterialContentVerificationService.Status.VERIFIED));
  var value=service.get(9L);assertThat(value.employer()).isEqualTo("Fixture Employer");assertThat(value.provider()).isEqualTo("fixture.example");assertThat(value.documents()).containsExactly(new ProviderUploadReadinessService.Document(66L,"RESUME","Actual Resume.docx",13L,"a".repeat(64),true));assertThat(value.preparationApprovalId()).isEqualTo(42L);assertThat(value.canAuthorize()).isFalse();verify(uploads).eligibility(9L);verifyNoMoreInteractions(uploads);
 }
 @Test void prerequisiteMessagesNeverAskToRepeatCompletedAnswers(){for(String code:List.of("AUTOMATION_PERMISSION","SESSION_NOT_READY_FOR_REVIEW","EXECUTION_IDENTITY_MISSING","EXECUTION_NOT_BEGUN","FIELD_PREPARATION_INCOMPLETE","PROVIDER_CAPABILITY_UNSUPPORTED","PROVIDER_IDENTITY_MISSING","OTHER"))assertThat(ProviderUploadReadinessService.explain(code)).doesNotContain("byte capability","adapter protocol","authorization ledger");}
}

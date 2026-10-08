package com.chengukargbo.careeros.writing;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
class WritingDocumentFilenameTest {
 @Test void authoritativeIdentityAndTypeNormalizeSafely(){assertThat(WritingDocumentFilename.name("Ada Example","Acme Health","Cover Letter","pdf",null)).isEqualTo("AdaExample_AcmeHealth_CoverLetter.pdf");assertThat(WritingDocumentFilename.name("Zoë 李","../Example\r\n","Cover Letter","DOCX",null)).isEqualTo("Zoe_Example_CoverLetter.docx");}
 @Test void emptyIdentityAndExplicitEmployerRequirementRemainSafe(){assertThat(WritingDocumentFilename.name(null,null,null,"pdf",null)).isEqualTo("Applicant_Employer_ApplicationWriting.pdf");assertThat(WritingDocumentFilename.name("Ada","Acme","Cover Letter","docx","../requested-name.pdf")).isEqualTo("_requested-name.docx");}
}

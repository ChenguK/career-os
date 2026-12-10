package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import com.chengukargbo.careeros.resume.StructuredResume;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ResumeWritingQualificationTest {
    final String question="Do you have three (3) years of professional experience as a technical writer or related writing experience?";
    final LocalDate today=LocalDate.of(2026,12,10);
    StructuredResume.Employment role(String start,String end,boolean current,String responsibility){return new StructuredResume.Employment("Fixture employer","Administrative assistant",null,start,end,current,List.of(responsibility),List.of(),List.of(),new StructuredResume.Provenance(1,3,"EXPERIENCE"));}
    StructuredResume resume(StructuredResume.Employment... roles){return new StructuredResume(null,null,List.of(),List.of(roles),List.of(),List.of(),List.of());}
    @Test void explicitDatedRelatedWritingEstablishesOnlyTheRequestedThreshold(){
        var job=role("Nov. 2022","Present",true,"Create procedural manuals and supporting materials.");
        assertThat(ResumeWritingQualification.years(question)).hasValue(3);
        assertThat(ResumeWritingQualification.supporting(question,resume(job),today)).containsExactly(job);
        assertThat(ResumeWritingQualification.supporting(question.replace("three (3)","seven (7)"),resume(job),today)).isEmpty();
        assertThat(ResumeWritingQualification.supporting(question.replace(" or related writing experience",""),resume(job),today)).isEmpty();
    }
    @Test void overlappingRolesCannotManufactureYearsAndIncompleteEvidenceNeverMeansNo(){
        var job=role("Jan 2025","Present",true,"Create procedural manuals.");
        assertThat(ResumeWritingQualification.supporting(question,resume(job,job),today)).isEmpty();
        assertThat(ResumeWritingQualification.supporting(question,resume(role("2020","Present",true,"Create procedural manuals.")),today)).isEmpty();
        assertThat(ResumeWritingQualification.supporting(question,resume(role("Jan 2020","Present",true,"Manage scheduling and documentation.")),today)).isEmpty();
        assertThat(ResumeWritingQualification.supporting(question,resume(role("Jan 2030","Present",true,"Create procedural manuals.")),today)).isEmpty();
    }
    @Test void compoundDegreeAndChangedScopeQuestionsAreNotInferred(){
        for(String text:List.of(question+" and a bachelor's degree?",question.replace("professional","volunteer"),question.replace("three (3)","three (4)"))) assertThat(ResumeWritingQualification.years(text)).isEmpty();
    }
    @Test void volunteerWorkAndNegatedResponsibilitiesCannotBecomeProfessionalExperience(){
        for(String responsibility:List.of("Volunteer work: Create procedural manuals.","Did not create procedural manuals."))
            assertThat(ResumeWritingQualification.supporting(question,resume(role("Jan 2020","Present",true,responsibility)),today)).isEmpty();
    }
}

package com.chengukargbo.careeros.preparation;

/** Observed control metadata, never applicant values or permission to execute. */
public record ApplicantFieldEvidence(String accessibleLabel, String inputName, String inputId,
    String inputType, String autocomplete, String scopeLabel) {
    public ApplicantFieldEvidence(String label,String name,String id,String type,String autocomplete){this(label,name,id,type,autocomplete,null);}
    public ApplicantFieldEvidence {
        scopeLabel=scopeLabel==null?null:scopeLabel.replaceAll("\\s+"," ").trim();
        accessibleLabel=accessibleLabel==null?null:accessibleLabel.replaceAll("\\s+"," ").trim();
    }
    public void validate() {
        for (String value : new String[]{accessibleLabel,inputName,inputId,inputType,autocomplete,scopeLabel})
            if (value != null && (value.length() > 1000 || value.chars().anyMatch(c -> c < 32)))
                throw new IllegalArgumentException("Invalid applicant field evidence");
    }
}

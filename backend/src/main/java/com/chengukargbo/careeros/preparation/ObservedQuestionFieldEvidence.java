package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;

/** Sidecar preserves immutable legacy observation rows and their historical fingerprints. */
@Entity
@Immutable
@Table(name = "observed_question_field_evidence")
public class ObservedQuestionFieldEvidence {
    @Id
    @Column(name = "observed_question_id")
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "observed_question_id")
    private ObservedQuestion question;

    @Column(name = "evidence_json", nullable = false, columnDefinition = "text")
    private String json;

    protected ObservedQuestionFieldEvidence() {}

    ObservedQuestionFieldEvidence(ObservedQuestion question, ApplicantFieldEvidence evidence) {
        this.question = question;
        evidence.validate();
        json = new tools.jackson.databind.ObjectMapper().writeValueAsString(evidence);
    }

    ApplicantFieldEvidence value() {
        return new tools.jackson.databind.ObjectMapper()
                .readValue(json, ApplicantFieldEvidence.class);
    }
}

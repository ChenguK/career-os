package com.chengukargbo.careeros.preparation;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class ApplicantFactResolutionService {
 public record Resolution(String externalId,String employerLabel,String canonicalIdentity,String canonicalKey,double confidence,String mappingEvidence,String authoritySource,String verifiedValue,boolean requiresHumanConfirmation){}
 private final ApplicantFactSemanticResolver semantics;private final PreparationAuthorityService authority;private final FormObservationSnapshotRepository snapshots;private final ObservedQuestionRepository questions;
 public ApplicantFactResolutionService(ApplicantFactSemanticResolver semantics,PreparationAuthorityService authority,FormObservationSnapshotRepository snapshots,ObservedQuestionRepository questions){this.semantics=semantics;this.authority=authority;this.snapshots=snapshots;this.questions=questions;}
 public List<Resolution> get(Long applicationId){var snapshot=snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId).orElse(null);if(snapshot==null)return List.of();List<Resolution> values=new ArrayList<>();for(var question:questions.findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(snapshot.getId())){if(!question.isActive())continue;var mapping=semantics.resolve(question.getQuestionText(),question.getAnswerType());if(mapping.identity()==null)continue;var value=authority.resolve(mapping.canonicalKey());values.add(new Resolution(question.getExternalQuestionId(),question.getQuestionText(),mapping.identity().name(),mapping.canonicalKey(),mapping.confidence(),mapping.evidence(),value.source().name(),value.safeValue(),mapping.requiresHumanConfirmation()||!value.available()));}return List.copyOf(values);}
}

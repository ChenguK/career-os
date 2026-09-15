package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ManualReviewContinuationDtos.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

@Service @Transactional
public class TextRestorationExecutionService {
    private final TextRestorationAuthorizationService authorizations;
    private final TextRestorationAuthorizationRepository repository;
    private final TextRestorationResultRepository results;
    TextRestorationExecutionService(TextRestorationAuthorizationService authorizations,
        TextRestorationAuthorizationRepository repository,TextRestorationResultRepository results){
        this.authorizations=authorizations;this.repository=repository;this.results=results;}
    @Transactional(readOnly=true)
    public RestorationExecutionContract contract(Long applicationId,Long authorizationId,Long sessionId){
        var value=authorizations.requireCurrent(authorizationId);identity(value,applicationId,sessionId);return contract(value,"CURRENT");}
    public RestorationExecutionContract begin(Long applicationId,Long authorizationId,BeginRestorationRequest request){
        var value=authorizations.requireCurrent(authorizationId);identity(value,applicationId,request.sessionId());
        value.consume();repository.saveAndFlush(value);return contract(value,"CONSUMED");}
    public List<RestorationResultRequest> record(Long applicationId,Long authorizationId,RecordRestorationResultsRequest request){
        var value=repository.findById(authorizationId).orElseThrow(()->error("Text restoration authorization not found"));
        identity(value,applicationId,request.sessionId());if(value.getConsumedAt()==null)throw error("Restoration interaction has not begun");
        if(results.existsByAuthorizationId(authorizationId))throw error("Restoration results already exist");
        if(request.results().size()!=value.getExpectedFieldCount())throw error("Restoration result count does not match authorization");
        var permitted=new HashSet<String>();value.getItems().forEach(i->permitted.add(i.getExternalId()+"\0"+i.getCanonicalKey()));
        var supplied=new HashSet<String>();for(var item:request.results()){
            String key=item.externalId()+"\0"+item.canonicalKey();if(!permitted.contains(key)||!supplied.add(key))throw error("Restoration result identity is invalid");
            TextRestorationResult.Outcome outcome;try{outcome=TextRestorationResult.Outcome.valueOf(item.outcome());}catch(IllegalArgumentException ex){throw error("Restoration result outcome is invalid");}
            results.save(new TextRestorationResult(value,item.externalId(),item.canonicalKey(),outcome,item.safeReason()));}
        results.flush();return List.copyOf(request.results());}
    private static void identity(TextRestorationAuthorization value,Long applicationId,Long sessionId){
        if(!Objects.equals(value.getApplicationId(),applicationId)||!Objects.equals(value.getSessionId(),sessionId)
            ||!value.isRefillAuthorized()||value.isUploadAuthorized()||value.isContextualAnswerAuthorized()||value.isSubmissionAuthorized())
            throw error("Text restoration authorization identity is invalid");}
    private static RestorationExecutionContract contract(TextRestorationAuthorization value,String status){return new RestorationExecutionContract(
        value.getId(),value.getApplicationId(),value.getSessionId(),value.getNormalizedFormUrl(),value.getExpectedFieldCount(),status,
        value.isRefillAuthorized(),value.isUploadAuthorized(),value.isContextualAnswerAuthorized(),value.isSubmissionAuthorized(),
        value.getItems().stream().map(i->new RestorationExecutionItem(i.getExternalId(),i.getCanonicalKey(),i.getInputType(),i.getApprovedValue(),i.getValueFormat())).toList());}
    private static BusinessValidationException error(String message){return new BusinessValidationException(message);}
}

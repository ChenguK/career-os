package com.chengukargbo.careeros.preparation;

import java.net.URI;
import org.springframework.stereotype.Component;
import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

@Component
final class GreenhouseMaterialUploadProviderPolicy implements MaterialUploadProviderPolicy {
    public String provider(){return "GREENHOUSE";}
    public boolean supports(AuthorizationContext context){if(context.atsType()!=AtsType.GREENHOUSE)return false;
        try{URI url=URI.create(context.formTarget().getNormalizedFormUrl());String host=url.getHost();String external=context.requirement().getExternalFieldId();
            return "https".equalsIgnoreCase(url.getScheme())&&(host.equalsIgnoreCase("boards.greenhouse.io")
                ||host.equalsIgnoreCase("job-boards.greenhouse.io"))&&context.formTarget().getExternalFormKey()!=null
                &&context.formTarget().getExternalFormKey().startsWith("greenhouse:")
                &&("name:resume".equals(external)||"id:resume".equals(external));}catch(RuntimeException ignored){return false;}}
    public AuthorizationDescriptor authorize(AuthorizationContext context){return new AuthorizationDescriptor(provider(),"SINGLE_FILE_UPLOAD",
        context.requirement().getExternalFieldId(),"FILE",1);}
    public void validateMutationObservation(MaterialUploadAuthorization authorization,String host,String sanitizedPath){
        if(!(host.equalsIgnoreCase("boards.greenhouse.io")||host.equalsIgnoreCase("job-boards.greenhouse.io")))
            throw new BusinessValidationException("Mutation observation is outside the authorized Greenhouse boundary");}
}

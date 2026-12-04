package com.chengukargbo.careeros.importing;

import com.chengukargbo.careeros.common.url.ApplicationUrlService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class ApplicationUrlNormalizer {

    private final ApplicationUrlService urlService;

    public ApplicationUrlNormalizer() {
        this(new ApplicationUrlService());
    }

    @Autowired
    public ApplicationUrlNormalizer(ApplicationUrlService urlService) {
        this.urlService = urlService;
    }

    public String normalize(String value) {
        return urlService.normalize(value);
    }
}

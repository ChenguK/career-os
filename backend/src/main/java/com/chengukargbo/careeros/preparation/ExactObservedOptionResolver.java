package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ExactObservedOptionResolver {
    public ObservedOption resolve(ObservedQuestion question, String authoritativeProviderValue) {
        if (authoritativeProviderValue == null || authoritativeProviderValue.isBlank()) {
            throw new BusinessValidationException("Exact option authority is missing");
        }
        List<ObservedOption> matches =
                question.getOptions().stream()
                        .filter(ObservedOption::isActive)
                        .filter(o -> authoritativeProviderValue.equals(o.getOptionValue()))
                        .toList();
        if (matches.size() != 1
                || matches.getFirst().getExternalOptionId() == null
                || matches.getFirst().getExternalOptionId().isBlank()) {
            throw new BusinessValidationException("Exact option identity is missing or ambiguous");
        }
        return matches.getFirst();
    }
}

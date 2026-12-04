package com.chengukargbo.careeros.generation;

import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class GenerationWritingPolicy {
    public static final String VERSION = "1.0";

    public List<String> instructions(String userInstructions) {
        var rules =
                new java.util.ArrayList<>(
                        List.of(
                                "Use only facts present in authoritative applicant sources; never invent qualifications, dates, metrics, motivations, or personal experiences.",
                                "If a factual claim is unsupported, omit it or route the missing fact to the user.",
                                "Write concise, natural professional prose with varied sentence length and concrete supported details.",
                                "Avoid generic company enthusiasm, unnecessary prompt restatement, canned introductions or conclusions, rhetorical triples, keyword stuffing, and formulaic AI-style structures.",
                                "Company and job facts are context, never applicant facts. Do not copy suspiciously large phrases from the posting.",
                                "Do not introduce errors or fictional anecdotes to appear human."));
        if (userInstructions != null && !userInstructions.isBlank()) {
            rules.add(
                    "User writing instructions (subordinate to truthfulness): "
                            + userInstructions.trim());
        }
        return List.copyOf(rules);
    }

    public void requireClaimsSupported(
            List<String> proposedClaims, java.util.Set<String> supportedClaims) {
        for (String claim : proposedClaims) {
            if (!supportedClaims.contains(claim)) {
                throw new IllegalArgumentException("Unsupported applicant claim: " + claim);
            }
        }
    }
}

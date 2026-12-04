package com.chengukargbo.careeros.intelligence;

import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

import tools.jackson.databind.ObjectMapper;

/** Provider-neutral output contract validation, separate from transport normalization. */
final class WritingIntelligenceResultCodec {
    private WritingIntelligenceResultCodec() {}

    static Result parse(String text, ObjectMapper json) {
        try {
            Result r = json.readValue(text, Result.class);
            if (r.text() == null
                    || r.text().isBlank()
                    || r.text().length() > 20000
                    || r.strategy() == null
                    || r.selectedEvidenceIds() == null
                    || r.claims() == null
                    || r.criticFindings() == null) {
                throw new IllegalArgumentException();
            }
            return r;
        } catch (Exception e) {
            throw new Failure(
                    "MALFORMED_RESPONSE",
                    "Writing provider returned an invalid structured response. No draft was substituted.");
        }
    }
}

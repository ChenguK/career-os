package com.chengukargbo.careeros.generation;

import java.net.URI;

/** Read-only provider port. Implementations must not send applicant information. */
public interface OfficialJobPostingSource {
    record Details(
            String company,
            String provider,
            String postingId,
            String applicationUrl,
            String location,
            com.chengukargbo.careeros.jobs.RemoteType arrangement,
            String employmentType,
            java.math.BigDecimal salaryMin,
            java.math.BigDecimal salaryMax,
            String currency,
            String salaryNotes,
            java.time.LocalDate datePosted) {}

    record Posting(
            String sourceUrl, String postingUrl, String title, String text, Details details) {
        public Posting(String sourceUrl, String postingUrl, String title, String text) {
            this(sourceUrl, postingUrl, title, text, null);
        }
    }

    default Posting discover(URI posting) {
        return retrieve(posting);
    }

    boolean supports(URI posting);

    Posting retrieve(URI posting);
}

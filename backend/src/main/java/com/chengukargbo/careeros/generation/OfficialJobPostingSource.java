package com.chengukargbo.careeros.generation;

import java.net.URI;

/** Read-only provider port. Implementations must not send applicant information. */
public interface OfficialJobPostingSource {
    record Posting(String sourceUrl,String postingUrl,String title,String text) {}
    boolean supports(URI posting);
    Posting retrieve(URI posting);
}

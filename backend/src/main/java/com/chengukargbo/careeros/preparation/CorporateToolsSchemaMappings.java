package com.chengukargbo.careeros.preparation;

import java.util.Map;

/** Versioned adapter-owned schema bindings. No labels, ordinals or text aliases. */
public final class CorporateToolsSchemaMappings {
    private CorporateToolsSchemaMappings() {}

    public static final String CONTRACT_VERSION = "corporate-tools-application-config-v2";
    public static final Map<String, String> PROFILE =
            Map.ofEntries(
                    Map.entry("id:jobs-app-field-first_name", "first_name"),
                            Map.entry("id:jobs-app-field-last_name", "last_name"),
                    Map.entry("id:jobs-app-field-email", "email"),
                            Map.entry("id:jobs-app-field-phone", "phone"),
                    Map.entry("id:jobs-app-field-mtkphj1l7b9itq", "city"),
                            Map.entry("id:jobs-app-field-state", "state_region"),
                    Map.entry("id:jobs-app-field-link_github", "github_url"),
                            Map.entry("id:jobs-app-field-link_linkedin", "linkedin_url"));
    public static final Map<String, String> ELIGIBILITY =
            Map.of(
                    "id:jobs-app-field-capable_of_job",
                    "essential_functions_with_or_without_accommodation",
                    "id:jobs-app-field-work_schedule",
                    "work_schedule_8_hours_5_days");
}

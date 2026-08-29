package com.chengukargbo.careeros.automation;

/** Provider-neutral signal that durable preparation evidence changed. */
public record PreparationReadinessChanged(Long applicationId) {
    public static PreparationReadinessChanged application(Long applicationId) {
        return new PreparationReadinessChanged(applicationId);
    }

    public static PreparationReadinessChanged allApplications() {
        return new PreparationReadinessChanged(null);
    }
}

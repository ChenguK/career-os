package com.chengukargbo.careeros.applications;

public enum ApplicationStatus {
    SAVED,
    PREPARING,
    APPLIED,
    PHONE_SCREEN,
    INTERVIEW_ONE,
    INTERVIEW_TWO,
    OFFER,
    REJECTED,
    WITHDRAWN,
    CLOSED;

    public static boolean conflictsWithApplicationDate(
            ApplicationStatus status, java.time.LocalDate date) {
        return date != null && (status == null || status == SAVED || status == PREPARING);
    }
}

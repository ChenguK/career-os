package com.chengukargbo.careeros.profile;

public final class ApplicantProfileNameResolver {
    private ApplicantProfileNameResolver() {}

    public static String fullName(String firstName, String lastName) {
        String first = normalize(firstName);
        String last = normalize(lastName);
        return first == null || last == null ? null : first + " " + last;
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

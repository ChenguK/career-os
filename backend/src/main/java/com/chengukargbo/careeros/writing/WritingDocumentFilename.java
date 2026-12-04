package com.chengukargbo.careeros.writing;

import java.text.Normalizer;

/** Delivery naming is separate from immutable historical artifact metadata. */
final class WritingDocumentFilename {
    private WritingDocumentFilename() {}

    static String name(
            String applicant, String employer, String type, String extension, String requiredName) {
        String ext = extension.equalsIgnoreCase("docx") ? "docx" : "pdf";
        if (requiredName != null && !requiredName.isBlank()) {
            return safe(requiredName.replaceFirst("(?i)\\.(pdf|docx)$", "")) + "." + ext;
        }
        return token(applicant, "Applicant")
                + "_"
                + token(employer, "Employer")
                + "_"
                + token(type, "ApplicationWriting")
                + "."
                + ext;
    }

    private static String token(String value, String fallback) {
        String clean =
                Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFKD)
                        .replaceAll("\\p{M}", "")
                        .replaceAll("[^A-Za-z0-9]", "");
        return clean.isEmpty() ? fallback : clean.substring(0, Math.min(clean.length(), 80));
    }

    private static String safe(String value) {
        return value.replaceAll("[\\\\/\\p{Cntrl}:*?\"<>|]", "_").replaceAll("^\\.+", "").trim();
    }
}

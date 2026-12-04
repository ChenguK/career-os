package com.chengukargbo.careeros.intelligence;

import java.text.Normalizer;
import java.util.Locale;

/** Representation only. Never substitutes verbs, technologies, negation, scope or duration. */
public final class WritingReferenceNormalization {
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return Normalizer.normalize(text, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("[‐‑‒–—]", "-")
                .replace('’', '\'')
                .replace('‘', '\'')
                .replace('“', '"')
                .replace('”', '"')
                .replaceAll("(?<=\\w)[,;:!?](?=\\s|$)", " ")
                .replaceAll("(?<=\\w)\\.(?=\\s|$)", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    public static boolean contains(String source, String reference) {
        String needle = normalize(reference);
        return !needle.isBlank() && normalize(source).contains(needle);
    }

    private WritingReferenceNormalization() {}
}

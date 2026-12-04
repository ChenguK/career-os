package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ProviderFormDtos.*;
import static com.chengukargbo.careeros.preparation.ProviderFormSafetyService.hash;

import java.text.Normalizer;
import java.util.*;

/** Core independently checks the worker's typed structural observation, never answer values. */
final class ProviderFormComparison {
    private ProviderFormComparison() {}

    static List<Diagnostic> compare(Contract expected, ObservationDtos.SnapshotInput observed) {
        var out = new ArrayList<Diagnostic>();
        var restored = new HashSet<>(expected.restoredExternalIds());
        var active =
                expected.questions().stream()
                        .filter(ObservationDtos.QuestionResponse::active)
                        .toList();
        for (var q :
                active.stream()
                        .filter(
                                q ->
                                        q.context() != null && q.context().survey()
                                                || q.required()
                                                || restored.contains(q.externalQuestionId())
                                                || observed.questions().stream()
                                                        .anyMatch(
                                                                v ->
                                                                        v.externalQuestionId()
                                                                                        .equals(
                                                                                                q
                                                                                                        .externalQuestionId())
                                                                                && v.required()))
                        .toList()) {
            var matches =
                    observed.questions().stream()
                            .filter(v -> v.externalQuestionId().equals(q.externalQuestionId()))
                            .toList();
            var current = matches.size() == 1 ? matches.getFirst() : null;
            Category category = null;
            if (current == null) {
                category =
                        q.required()
                                ? Category.REQUIRED_QUESTION_MISSING
                                : Category.OPTIONAL_QUESTION_MISSING;
            } else if (current.availability() != null
                    && current.availability() != ObservationDtos.Availability.AVAILABLE) {
                category = Category.QUESTION_NOT_OBSERVABLE;
            } else if (q.context() != null && !Objects.equals(q.context(), current.context())) {
                category = Category.QUESTION_IDENTITY_CHANGED;
            } else if (current.answerType() != q.answerType()) {
                category = Category.CONTROL_TYPE_CHANGED;
            } else if (!text(current.questionText()).equals(text(q.questionText()))) {
                category = Category.QUESTION_MEANING_CHANGED;
            } else if (current.required() != q.required()) {
                category = Category.REQUIREDNESS_CHANGED;
            } else if (!expectedOptions(q).equals(observedOptions(current))) {
                category = Category.ANSWER_CHOICE_UNAVAILABLE;
            }
            if (category != null) {
                add(out, question(category, q, current));
            }
        }
        for (var q :
                observed.questions().stream()
                        .filter(
                                q ->
                                        active.stream()
                                                .noneMatch(
                                                        old ->
                                                                old.externalQuestionId()
                                                                        .equals(
                                                                                q
                                                                                        .externalQuestionId())))
                        .toList()) {
            boolean judgment =
                    text(q.questionText())
                            .matches(
                                    ".*(certif|attest|declar|consent|salary|compensation|sponsor|work authori[sz]|legal|agree to|citizen).*");
            add(
                    out,
                    question(
                            q.context() != null && q.context().survey()
                                    ? Category.SURVEY_REVIEW_REQUIRED
                                    : judgment
                                            ? Category.REQUIRED_ATTESTATION_ADDED
                                            : q.required()
                                                    ? Category.NEW_REQUIRED_QUESTION
                                                    : Category.OPTIONAL_QUESTION_ADDED,
                            null,
                            q));
        }
        for (var q : observed.questions()) {
            if (q.required()
                    && q.availability() != null
                    && q.availability() != ObservationDtos.Availability.AVAILABLE
                    && active.stream()
                            .noneMatch(
                                    old ->
                                            old.externalQuestionId()
                                                    .equals(q.externalQuestionId()))) {
                add(out, question(Category.QUESTION_NOT_OBSERVABLE, null, q));
            }
        }
        for (var m : observed.materialRequirements()) {
            if (m.required()
                    && m.availability() != null
                    && m.availability() != ObservationDtos.Availability.AVAILABLE
                    && expected.documents().stream()
                            .noneMatch(old -> old.externalId().equals(m.externalFieldId()))) {
                add(
                        out,
                        new Diagnostic(
                                1,
                                Stage.COMPATIBILITY_VALIDATION,
                                Category.QUESTION_NOT_OBSERVABLE,
                                null,
                                ItemKind.DOCUMENT,
                                hash(m.externalFieldId()),
                                Control.NONE,
                                Control.FILE,
                                null,
                                true,
                                null,
                                null,
                                null,
                                null,
                                true,
                                true,
                                true,
                                null,
                                List.of()));
            }
        }
        for (var q : observed.questions()) {
            if (q.required()
                    && !restored.contains(q.externalQuestionId())
                    && active.stream()
                            .anyMatch(
                                    old ->
                                            old.externalQuestionId()
                                                    .equals(q.externalQuestionId()))) {
                add(out, question(Category.MISSING_APPROVED_REQUIRED_ANSWER, null, q));
            }
        }
        for (var document : expected.documents()) {
            var current =
                    observed.materialRequirements().stream()
                            .filter(m -> m.externalFieldId().equals(document.externalId()))
                            .findFirst()
                            .orElse(null);
            Category category =
                    current == null
                                    || !current.materialType()
                                            .name()
                                            .equals(document.materialType())
                            ? Category.DOCUMENT_CONTROL_MISSING
                            : current.availability() != null
                                            && current.availability()
                                                    != ObservationDtos.Availability.AVAILABLE
                                    ? Category.QUESTION_NOT_OBSERVABLE
                                    : !accepts(
                                                    current.acceptTypes(),
                                                    document.mime(),
                                                    document.extension())
                                            ? Category.DOCUMENT_FORMAT_UNSUPPORTED
                                            : null;
            if (category != null) {
                add(
                        out,
                        new Diagnostic(
                                1,
                                Stage.COMPATIBILITY_VALIDATION,
                                category,
                                null,
                                ItemKind.DOCUMENT,
                                hash(document.externalId()),
                                Control.FILE,
                                current == null ? Control.NONE : Control.FILE,
                                document.required(),
                                current == null ? null : current.required(),
                                null,
                                null,
                                null,
                                null,
                                true,
                                true,
                                true,
                                category == Category.DOCUMENT_FORMAT_UNSUPPORTED
                                        ? format(document.mime())
                                        : null,
                                current == null ? List.of() : formats(current.acceptTypes())));
            }
        }
        for (var current :
                observed.materialRequirements().stream()
                        .filter(
                                m ->
                                        m.required()
                                                && expected.documents().stream()
                                                        .noneMatch(
                                                                old ->
                                                                        old.externalId()
                                                                                .equals(
                                                                                        m
                                                                                                .externalFieldId())))
                        .toList()) {
            add(
                    out,
                    new Diagnostic(
                            1,
                            Stage.COMPATIBILITY_VALIDATION,
                            Category.DOCUMENT_CONTROL_MISSING,
                            null,
                            ItemKind.DOCUMENT,
                            hash(current.externalFieldId()),
                            Control.NONE,
                            Control.FILE,
                            null,
                            true,
                            null,
                            null,
                            null,
                            null,
                            true,
                            true,
                            true,
                            null,
                            List.of()));
        }
        return List.copyOf(out);
    }

    private static void add(List<Diagnostic> out, Diagnostic value) {
        if (out.size() < 64) {
            out.add(value);
        }
    }

    private static Diagnostic question(
            Category category,
            ObservationDtos.QuestionResponse expected,
            ObservationDtos.QuestionInput observed) {
        boolean material = category != Category.OPTIONAL_QUESTION_ADDED;
        return new Diagnostic(
                1,
                Stage.COMPATIBILITY_VALIDATION,
                category,
                null,
                ItemKind.QUESTION,
                hash(
                        expected == null
                                ? observed.externalQuestionId()
                                : expected.externalQuestionId()),
                expected == null ? Control.NONE : Control.valueOf(expected.answerType().name()),
                observed == null ? Control.NONE : Control.valueOf(observed.answerType().name()),
                expected == null ? null : expected.required(),
                observed == null ? null : observed.required(),
                expected == null ? null : expectedOptions(expected).size(),
                observed == null ? null : observedOptions(observed).size(),
                expected == null
                        ? null
                        : hash(text(expected.questionText()) + expectedOptions(expected)),
                observed == null
                        ? null
                        : hash(text(observed.questionText()) + observedOptions(observed)),
                material,
                observed != null && observed.required(),
                true,
                null,
                List.of());
    }

    private record Option(String id, String value, String label) {}

    private static List<Option> expectedOptions(ObservationDtos.QuestionResponse q) {
        return q.options().stream()
                .filter(ObservationDtos.OptionResponse::active)
                .map(o -> new Option(o.externalOptionId(), o.value(), text(o.label())))
                .sorted(Comparator.comparing(Option::id))
                .toList();
    }

    private static List<Option> observedOptions(ObservationDtos.QuestionInput q) {
        return q.options().stream()
                .map(o -> new Option(o.externalOptionId(), o.value(), text(o.label())))
                .sorted(Comparator.comparing(Option::id))
                .toList();
    }

    private static Format format(String mime) {
        return mime.equalsIgnoreCase("application/pdf")
                ? Format.PDF
                : mime.equalsIgnoreCase(
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                        ? Format.DOCX
                        : Format.OTHER;
    }

    private static List<Format> formats(String accept) {
        if (accept == null || accept.isBlank()) {
            return List.of(Format.ANY);
        }
        return Arrays.stream(accept.split(","))
                .map(
                        v ->
                                v.trim().equalsIgnoreCase(".pdf")
                                        ? Format.PDF
                                        : v.trim().equalsIgnoreCase(".docx")
                                                ? Format.DOCX
                                                : v.trim().equals("*/*")
                                                        ? Format.ANY
                                                        : format(v.trim()))
                .distinct()
                .toList();
    }

    private static String text(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
                .replaceAll("\\s*\\*+\\s*$", "")
                .replaceAll("\\s+", " ")
                .trim()
                .replaceAll(":$", "")
                .toLowerCase(Locale.ROOT);
    }

    private static boolean accepts(String accept, String mime, String extension) {
        if (accept == null || accept.isBlank()) {
            return true;
        }
        return Arrays.stream(accept.split(","))
                .map(v -> v.trim().toLowerCase(Locale.ROOT))
                .anyMatch(
                        v ->
                                v.equals("*/*")
                                        || v.equals(mime.toLowerCase(Locale.ROOT))
                                        || v.startsWith(".")
                                                && v.equals(extension.toLowerCase(Locale.ROOT))
                                        || v.endsWith("/*")
                                                && mime.toLowerCase(Locale.ROOT)
                                                        .startsWith(
                                                                v.substring(0, v.length() - 1)));
    }
}

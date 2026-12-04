package com.chengukargbo.careeros.intelligence;

import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

import tools.jackson.databind.ObjectMapper;

import java.util.*;
import java.util.regex.*;

/** Allowlisted diagnostic projection. Provider free text may echo private input and is never persisted verbatim. */
final class GroqFailureClassifier {
    static Failure classify(
            int status,
            String body,
            String requestId,
            Request request,
            String model,
            String secret,
            ObjectMapper json) {
        String type = null, code = null, param = null, message = "";
        try {
            var error = json.readTree(body).path("error");
            type = safeIdentifier(error.path("type").asText(), secret);
            code = safeIdentifier(error.path("code").asText(), secret);
            param = safeIdentifier(error.path("param").asText(), secret);
            message = error.path("message").asText("").toLowerCase(Locale.ROOT);
        } catch (Exception invalid) {
            /* Malformed/HTML errors are not safe messages. */
        }
        String classification;
        if (status == 401 || status == 403) {
            classification = "AUTHENTICATION_FAILED";
        } else if (status == 413
                || message.contains("request too large")
                || message.contains("context length")
                || "context_length_exceeded".equals(code)) {
            classification = "PAYLOAD_TOO_LARGE";
        } else if (status == 429 || "rate_limit_exceeded".equals(code)) {
            classification = "RATE_LIMITED";
        } else if (status >= 500 || status == 498) {
            classification = "PROVIDER_UNAVAILABLE";
        } else if ((message.contains("unsupported") || message.contains("not support"))
                && (message.contains("schema")
                        || message.contains("structured")
                        || message.contains("response_format"))) {
            classification = "STRUCTURED_OUTPUT_UNSUPPORTED";
        } else if (message.contains("unsupported") || message.contains("not support")) {
            classification = "CAPABILITY_UNSUPPORTED";
        } else if (status == 400 || status == 422) {
            classification = "REQUEST_INVALID";
        } else {
            classification = "PROVIDER_REJECTED";
        }
        boolean retryable = Set.of("RATE_LIMITED", "PROVIDER_UNAVAILABLE").contains(classification);
        String retryability =
                retryable
                        ? "AFTER_DELAY"
                        : Set.of("REQUEST_INVALID", "PAYLOAD_TOO_LARGE").contains(classification)
                                ? "AFTER_REQUEST_REPAIR"
                                : Set.of(
                                                        "STRUCTURED_OUTPUT_UNSUPPORTED",
                                                        "CAPABILITY_UNSUPPORTED",
                                                        "AUTHENTICATION_FAILED")
                                                .contains(classification)
                                        ? "AFTER_CONFIGURATION_OR_CONTRACT_REPAIR"
                                        : "NOT_RETRYABLE_UNCHANGED";
        boolean tokenError =
                classification.equals("PAYLOAD_TOO_LARGE")
                        && (message.contains("token") || message.contains("tpm"));
        Long limit = tokenError ? number(message, "limit[: ]+([0-9]+)") : null,
                requested = tokenError ? number(message, "requested[: ]+([0-9]+)") : null;
        String safe =
                "Groq rejected the request: "
                        + classification.toLowerCase(Locale.ROOT).replace('_', ' ')
                        + ".";
        if (param != null) {
            safe += " Parameter: " + param + ".";
        }
        if (limit != null && requested != null) {
            safe += " Token limit " + limit + "; requested " + requested + ".";
        }
        safe += " Free-form provider message omitted to avoid echoed request data.";
        String correlation =
                requestId != null
                                && (requestId.matches("req_[A-Za-z0-9_-]{1,120}")
                                        || requestId.matches("[a-fA-F0-9-]{36}"))
                                && !containsSecret(requestId, secret)
                        ? requestId
                        : null;
        var diagnostics =
                new ProviderFailureDiagnostics(
                        status,
                        type,
                        code,
                        safe,
                        correlation,
                        request == null ? null : request.capability().name(),
                        "GROQ",
                        model,
                        classification,
                        retryability,
                        retryable,
                        param,
                        limit,
                        requested);
        return new Failure(
                "INTELLIGENCE_" + classification,
                "CareerOS couldn't generate suggestions. Your draft was not changed. "
                        + (retryable
                                ? "You may explicitly try again later."
                                : "The provider request or configuration needs repair before an unchanged retry."),
                diagnostics);
    }

    private static boolean containsSecret(String text, String secret) {
        return secret != null && !secret.isBlank() && text.contains(secret);
    }

    private static String safeIdentifier(String text, String secret) {
        return text != null
                        && !text.isBlank()
                        && text.length() <= 80
                        && text.matches("[A-Za-z0-9_.-]+")
                        && !containsSecret(text, secret)
                        && !text.matches("(?i).*(sk-|gsk_|org_|bearer|password).*")
                ? text
                : null;
    }

    private static Long number(String message, String pattern) {
        var matcher = Pattern.compile(pattern).matcher(message);
        try {
            return matcher.find() ? Long.valueOf(matcher.group(1)) : null;
        } catch (Exception large) {
            return null;
        }
    }

    private GroqFailureClassifier() {}
}

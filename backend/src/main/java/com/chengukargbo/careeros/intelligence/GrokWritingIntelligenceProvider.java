package com.chengukargbo.careeros.intelligence;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

/** Explicitly selected xAI adapter; existing writing contract, no provider fallback. */
@Component
public class GrokWritingIntelligenceProvider implements WritingIntelligenceProvider {
    interface Transport {
        Reply send(HttpRequest request) throws Exception;
    }

    record Reply(int status, String body) {}

    private final String key, model;
    private final ObjectMapper json;
    private final Transport transport;

    @org.springframework.beans.factory.annotation.Autowired
    public GrokWritingIntelligenceProvider(
            @Value("${careeros.intelligence.grok.api-key:}") String key,
            @Value("${careeros.intelligence.grok.model:}") String model,
            ObjectMapper json) {
        this(key, model, json, network());
    }

    GrokWritingIntelligenceProvider(
            String key, String model, ObjectMapper json, Transport transport) {
        this.key = key;
        this.model = model;
        this.json = json;
        this.transport = transport;
    }

    private static Transport network() {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        return request -> {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        };
    }

    public String id() {
        return "GROK";
    }

    public String model() {
        return model;
    }

    public boolean available() {
        return key != null
                && !key.isBlank()
                && !key.contains("<")
                && model != null
                && model.matches("[A-Za-z0-9._/-]+")
                && !model.isBlank();
    }

    public Result generate(Request request) {
        if (!available()) {
            throw new Failure(
                    "PROVIDER_UNAVAILABLE",
                    "Grok writing is not configured. Your saved facts and writing are unchanged.");
        }
        if (!Set.of(
                        Capability.ANSWER_WRITER,
                        Capability.COVER_LETTER_WRITER,
                        Capability.WRITING_CRITIC,
                        Capability.KNOWLEDGE_INTERPRETER)
                .contains(request.capability())) {
            throw new Failure(
                    "INTELLIGENCE_CAPABILITY_UNSUPPORTED",
                    "This Grok adapter does not support the requested writing capability. No request was sent.");
        }
        try {
            var body =
                    Map.of(
                            "model",
                            model,
                            "messages",
                            List.of(
                                    Map.of(
                                            "role",
                                            "system",
                                            "content",
                                            FactFirstAnswer.current(request)
                                                    ? (request.capability()
                                                                    == Capability.ANSWER_WRITER
                                                            ? FactFirstAnswer.editorInstructions(
                                                                    request)
                                                            : FactFirstAnswer.reviewInstructions(
                                                                    request))
                                                    : GroqWritingIntelligenceProvider
                                                            .instructions()),
                                    Map.of(
                                            "role",
                                            "user",
                                            "content",
                                            json.writeValueAsString(
                                                    ApplicantWritingContext.wirePacket(
                                                            request, json)))),
                            "max_tokens",
                            3500,
                            "stream",
                            false,
                            "response_format",
                            Map.of(
                                    "type",
                                    "json_schema",
                                    "json_schema",
                                    Map.of(
                                            "name",
                                            "careeros_writing_result",
                                            "strict",
                                            true,
                                            "schema",
                                            GroqWritingIntelligenceProvider.schema(request))));
            var wire =
                    HttpRequest.newBuilder(URI.create("https://api.x.ai/v1/chat/completions"))
                            .timeout(Duration.ofSeconds(45))
                            .header("Authorization", "Bearer " + key)
                            .header("Content-Type", "application/json")
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            json.writeValueAsString(body)))
                            .build();
            var response = transport.send(wire);
            if (response.status() != 200) {
                throw new Failure(
                        switch (response.status()) {
                            case 401, 403 -> "INTELLIGENCE_AUTHENTICATION_FAILED";
                            case 429 -> "INTELLIGENCE_RATE_LIMITED";
                            case 404 -> "INTELLIGENCE_MODEL_UNAVAILABLE";
                            default -> "PROVIDER_ERROR";
                        },
                        "Grok could not complete the request (HTTP "
                                + response.status()
                                + "). No automatic retry or fallback occurred.");
            }
            var root = json.readTree(response.body());
            var choice = root.path("choices").path(0);
            if (!"stop".equals(choice.path("finish_reason").asText())) {
                throw new Failure(
                        "INCOMPLETE_RESPONSE",
                        "Grok did not finish the response. No automatic retry was made.");
            }
            if (!model.equals(root.path("model").asText())) {
                throw new Failure(
                        "INTELLIGENCE_MODEL_UNAVAILABLE",
                        "Grok returned a different model identity. Select the exact model explicitly.");
            }
            return WritingIntelligenceResultCodec.parse(
                    choice.path("message").path("content").asText(), json);
        } catch (Failure safe) {
            throw safe;
        } catch (HttpTimeoutException timeout) {
            throw new Failure(
                    "TIMEOUT", "Grok timed out. No automatic retry or provider switch occurred.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new Failure(
                    "INTERRUPTED",
                    "Grok writing was interrupted. Your saved clarification remains available.");
        } catch (Exception unavailable) {
            throw new Failure(
                    "PROVIDER_ERROR",
                    "Grok could not return a usable response. Your saved facts and draft remain unchanged.");
        }
    }
}

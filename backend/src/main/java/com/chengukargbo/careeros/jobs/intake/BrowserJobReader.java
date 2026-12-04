package com.chengukargbo.careeros.jobs.intake;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.List;

/** Read-only mode of the existing browser worker. No application identity or credentials. */
@Component
public class BrowserJobReader {
    public record Observation(
            String state,
            String sourceUrl,
            String postingUrl,
            String title,
            String company,
            String text,
            String location,
            String method,
            List<String> missing,
            java.util.Map<String, Object> diagnostic) {
        public Observation(
                String state,
                String sourceUrl,
                String postingUrl,
                String title,
                String company,
                String text,
                String location,
                String method,
                List<String> missing) {
            this(
                    state,
                    sourceUrl,
                    postingUrl,
                    title,
                    company,
                    text,
                    location,
                    method,
                    missing,
                    java.util.Map.of());
        }
    }

    private final String node;
    private final Path directory;

    public BrowserJobReader(
            @Value("${careeros.worker.node:${CAREEROS_WORKER_NODE:node}}") String node,
            @Value("${careeros.worker.directory:../careeros-worker}") String directory) {
        this.node = node;
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    public Process launch(String sessionId, String token) {
        try {
            var builder =
                    new ProcessBuilder(node, "dist/index.js")
                            .directory(directory.toFile())
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .redirectError(ProcessBuilder.Redirect.DISCARD);
            builder.environment().keySet().removeIf(k -> k.startsWith("CAREEROS_"));
            builder.environment().put("CAREEROS_JOB_INTAKE_SESSION_ID", sessionId);
            builder.environment().put("CAREEROS_INTAKE_WORKER_TOKEN", token);
            builder.environment().put("CAREEROS_API_URL", "http://127.0.0.1:8080");
            return builder.start();
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("The read-only job browser could not start");
        }
    }
}

package com.chengukargbo.careeros.preparation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;

@Service
public class ObservationFailureSpool {
    record Pending(
            Long applicationId, Long sessionId, ObservationDiagnosticDtos.Evidence evidence) {}

    private final Path directory;
    private final ObservationDiagnosticService service;
    private final ObjectMapper json = new ObjectMapper();

    public ObservationFailureSpool(
            ObservationDiagnosticService service,
            @Value(
                            "${careeros.worker.observation-failure-spool:${java.io.tmpdir}/careeros-observation-failures}")
                    String directory) {
        this.service = service;
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    Path retain(Long app, Long session, ObservationDiagnosticDtos.Evidence e) throws IOException {
        if (app == null || session == null || app <= 0 || session <= 0 || e.category() == null) {
            throw new IOException("Invalid failure ownership");
        }
        ObservationDiagnosticService.validate(e);
        Files.createDirectories(
                directory,
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        var target = directory.resolve(app + "-" + session + ".json");
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            return target;
        }
        var temporary =
                Files.createTempFile(
                        directory,
                        "observation-",
                        ".pending",
                        PosixFilePermissions.asFileAttribute(
                                PosixFilePermissions.fromString("rw-------")));
        try {
            Files.writeString(temporary, json.writeValueAsString(new Pending(app, session, e)));
            try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
        return target;
    }

    void persist(Long app, Long session, ObservationDiagnosticDtos.Evidence e) {
        try {
            var file = retain(app, session, e);
            Thread.ofVirtual().start(() -> replay(file));
        } catch (IOException failure) { // Do not lose available evidence when the local disk is
            // unavailable.
            service.workerExited(app, session, e);
        }
    }

    void replay(Path file) {
        Pending pending;
        try {
            if (!file.getParent().equals(directory)
                    || Files.isSymbolicLink(file)
                    || Files.size(file) > 8192) {
                return;
            }
            pending = json.readValue(Files.readString(file), Pending.class);
            if (pending.applicationId() == null
                    || pending.sessionId() == null
                    || !file.getFileName()
                            .toString()
                            .equals(
                                    pending.applicationId()
                                            + "-"
                                            + pending.sessionId()
                                            + ".json")) {
                return;
            }
            ObservationDiagnosticService.validate(pending.evidence());
        } catch (IOException | RuntimeException invalid) {
            return;
        }
        while (!Thread.currentThread().isInterrupted()) {
            try {
                service.workerExited(
                        pending.applicationId(), pending.sessionId(), pending.evidence());
                Files.deleteIfExists(file);
                return;
            } catch (RuntimeException | IOException unavailable) {
                try {
                    Thread.sleep(30000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    void recover() {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (var files = Files.list(directory)) {
            files.filter(file -> file.getFileName().toString().matches("[0-9]+-[0-9]+\\.json"))
                    .limit(200)
                    .forEach(file -> Thread.ofVirtual().start(() -> replay(file)));
        } catch (IOException ignored) {
        }
    }
}

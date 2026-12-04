package com.chengukargbo.careeros.humanreview;

import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;

/** Only handles registered by the owning launcher; never broad process discovery. */
@Service
public class OwnedSupervisedWorkerRegistry {
    private final Map<Long, Set<Process>> owned = new ConcurrentHashMap<>();

    public void registerIntake(Long session, Process process, Runnable afterExit) {
        register(Math.negateExact(session), process, afterExit);
    }

    public boolean hasLiveIntake(Long session) {
        return hasLiveWorker(Math.negateExact(session));
    }

    public void stopIntake(Long session) {
        stop(Math.negateExact(session));
    }

    public void register(Long id, Process process) {
        register(id, process, () -> {});
    }

    public void register(Long id, Process process, Runnable afterExit) {
        owned.computeIfAbsent(id, k -> ConcurrentHashMap.newKeySet()).add(process);
        process.onExit()
                .thenRun(
                        () -> {
                            var set = owned.get(id);
                            if (set != null) {
                                set.remove(process);
                                if (set.isEmpty()) {
                                    owned.remove(id, set);
                                }
                            }
                            afterExit.run();
                        });
    }

    public boolean hasLiveWorker(Long id) {
        var processes = owned.get(id);
        return processes != null && processes.stream().anyMatch(Process::isAlive);
    }

    public boolean hasOtherLiveWorker(Long id, Long pid) {
        var processes = owned.get(id);
        return processes != null
                && processes.stream().anyMatch(p -> p.isAlive() && (pid == null || p.pid() != pid));
    }

    public void stop(Long id) {
        var processes = owned.remove(id);
        if (processes != null) {
            processes.forEach(OwnedSupervisedWorkerRegistry::stopProcess);
        }
    }

    static void stopProcess(Process process) {
        var children = process.descendants().toList();
        try {
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroy();
                if (!process.waitFor(2, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        } finally {
            children.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroy);
            children.stream()
                    .filter(ProcessHandle::isAlive)
                    .forEach(ProcessHandle::destroyForcibly);
        }
    }
}

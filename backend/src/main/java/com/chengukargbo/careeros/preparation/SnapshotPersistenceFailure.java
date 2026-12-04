package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.Reason;

import org.springframework.transaction.support.*;

/** Bounded first-cause evidence. Never copies exception messages, SQL, or provider values. */
public final class SnapshotPersistenceFailure extends RuntimeException {
    public enum Stage {
        SNAPSHOT_FLUSH,
        READINESS_RECONCILIATION
    }

    public enum Entity {
        FORM_OBSERVATION_SNAPSHOT,
        APPLICATION_AUTOMATION
    }

    public enum Operation {
        SAVE_AND_FLUSH,
        ASSESS_READINESS
    }

    public enum OriginalException {
        BusinessValidationException,
        DataIntegrityViolationException,
        InvalidDataAccessApiUsageException,
        IllegalStateException,
        UnexpectedRollbackException,
        RuntimeException,
        Unknown
    }

    public record Detail(
            Stage stage,
            Entity entity,
            Operation operation,
            OriginalException originalException,
            Reason reason,
            boolean flushBegan,
            boolean snapshotIdentityAllocated,
            boolean childPersistenceBegan,
            Boolean rollbackOnlyObserved,
            boolean snapshotCommitted) {}

    private final Detail detail;
    private static final Object SCOPE = new Object();

    private record Scope(boolean allocated, boolean children) {}

    private SnapshotPersistenceFailure(
            RuntimeException primary, Stage stage, boolean allocated, boolean children) {
        super("Snapshot persistence failed at " + stage, primary);
        OriginalException type;
        try {
            type = OriginalException.valueOf(primary.getClass().getSimpleName());
        } catch (IllegalArgumentException unknown) {
            type = OriginalException.Unknown;
        }
        Boolean rollback =
                TransactionSynchronizationManager.isActualTransactionActive()
                        ? TransactionSynchronizationManager.getResourceMap().values().stream()
                                .filter(ResourceHolderSupport.class::isInstance)
                                .map(ResourceHolderSupport.class::cast)
                                .anyMatch(ResourceHolderSupport::isRollbackOnly)
                        : null;
        detail =
                new Detail(
                        stage,
                        stage == Stage.SNAPSHOT_FLUSH
                                ? Entity.FORM_OBSERVATION_SNAPSHOT
                                : Entity.APPLICATION_AUTOMATION,
                        stage == Stage.SNAPSHOT_FLUSH
                                ? Operation.SAVE_AND_FLUSH
                                : Operation.ASSESS_READINESS,
                        type,
                        ObservationBackendFailure.reason(primary),
                        true,
                        allocated,
                        children,
                        rollback,
                        false);
    }

    public Detail detail() {
        return detail;
    }

    static RuntimeException flush(RuntimeException primary, boolean allocated, boolean children) {
        return primary instanceof SnapshotPersistenceFailure
                ? primary
                : new SnapshotPersistenceFailure(
                        primary, Stage.SNAPSHOT_FLUSH, allocated, children);
    }

    public static RuntimeException readiness(RuntimeException primary) {
        var scope = (Scope) TransactionSynchronizationManager.getResource(SCOPE);
        return scope == null || primary instanceof SnapshotPersistenceFailure
                ? primary
                : new SnapshotPersistenceFailure(
                        primary,
                        Stage.READINESS_RECONCILIATION,
                        scope.allocated(),
                        scope.children());
    }

    static void acceptedBeforeCommit(boolean allocated, boolean children) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.hasResource(SCOPE)) {
            return;
        }
        TransactionSynchronizationManager.bindResource(SCOPE, new Scope(allocated, children));
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        TransactionSynchronizationManager.unbindResourceIfPossible(SCOPE);
                    }
                });
    }
}

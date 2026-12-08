package com.shreenidhi.microfin.core.pipeline;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Test-only {@link StageSubjectPort} backed by an in-memory map and per-application lock (spec §11). */
public class InMemoryStageSubjectPort implements StageSubjectPort {

    private final LoanType loanType;
    private final String schemaName;
    private final String tableName;
    private final ConcurrentHashMap<Long, Entry> store = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, ReentrantLock> locks = new ConcurrentHashMap<>();

    public InMemoryStageSubjectPort(LoanType loanType, String schemaName, String tableName) {
        this.loanType = loanType;
        this.schemaName = schemaName;
        this.tableName = tableName;
    }

    public void seed(
        Long applicationId,
        String currentStage,
        StageStatus stageStatus,
        ApplicationStatus status,
        Long branchId,
        Long assignedUserId
    ) {
        store.put(applicationId, new Entry(
            new StageState(currentStage, stageStatus, status, branchId, assignedUserId),
            null));
    }

    public Optional<String> rejectionReason(Long applicationId) {
        Entry e = store.get(applicationId);
        return e == null ? Optional.empty() : Optional.ofNullable(e.rejectionReason());
    }

    public void clear() {
        store.clear();
        locks.clear();
    }

    @Override
    public LoanType loanType() {
        return loanType;
    }

    @Override
    public String schemaName() {
        return schemaName;
    }

    @Override
    public String tableName() {
        return tableName;
    }

    @Override
    public Optional<StageState> lock(Long applicationId) {
        ReentrantLock lock = locks.computeIfAbsent(applicationId, ignored -> new ReentrantLock());
        lock.lock();
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            Entry snapshot = store.get(applicationId);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    try {
                        if (status != STATUS_COMMITTED) {
                            if (snapshot == null) {
                                store.remove(applicationId);
                            } else {
                                store.put(applicationId, snapshot);
                            }
                        }
                    } finally {
                        if (lock.isHeldByCurrentThread()) {
                            lock.unlock();
                        }
                    }
                }
            });
        } else {
            // Pure unit test without a Spring transaction: release immediately after reading
            lock.unlock();
        }
        Entry e = store.get(applicationId);
        return e == null ? Optional.empty() : Optional.of(e.state());
    }

    @Override
    public Optional<StageState> find(Long applicationId) {
        Entry e = store.get(applicationId);
        return e == null ? Optional.empty() : Optional.of(e.state());
    }

    @Override
    public void apply(Long applicationId, StageChange change) {
        Entry current = store.get(applicationId);
        if (current == null) {
            throw new IllegalStateException("Application not found in test store: " + applicationId);
        }
        StageState next = new StageState(
            change.currentStage(),
            change.stageStatus(),
            change.status(),
            current.state().branchId(),
            current.state().assignedUserId());
        String reason = change.rejectionReason() != null ? change.rejectionReason() : current.rejectionReason();
        store.put(applicationId, new Entry(next, reason));
    }

    private record Entry(StageState state, String rejectionReason) {
    }
}

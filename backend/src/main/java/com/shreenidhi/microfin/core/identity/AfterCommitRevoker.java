package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.core.auth.RevokeReason;
import com.shreenidhi.microfin.core.auth.SessionRevoker;
import java.util.Collection;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Schedules {@link SessionRevoker#revokeAll(Long, RevokeReason)} to execute after the outer
 * transaction commits, in a fresh transaction, logging failures at WARN without rolling back saves (T-24 §8).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AfterCommitRevoker {

    private final SessionRevoker sessionRevoker;
    private final PlatformTransactionManager transactionManager;

    public void revokeAfterCommit(Collection<Long> loginIds, RevokeReason reason) {
        if (loginIds == null || loginIds.isEmpty()) {
            return;
        }
        var uniqueIds = loginIds.stream().distinct().toList();
        Runnable task = () -> revokeAllSafely(uniqueIds, reason);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private void revokeAllSafely(Collection<Long> loginIds, RevokeReason reason) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        for (Long loginId : loginIds) {
            try {
                template.executeWithoutResult(status -> sessionRevoker.revokeAll(loginId, reason));
            } catch (RuntimeException ex) {
                log.warn("Post-commit session revocation failed for loginId={} reason={}: {}",
                    loginId, reason, ex.getMessage());
            }
        }
    }
}


package com.shreenidhi.microfin.core.notify;

import com.shreenidhi.microfin.common.jobs.JobRunner;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Polls {@code sn_core.notification_outbox} every 60 seconds and dispatches due {@code EMAIL} rows (T-26 rule 15). */
@Component
@Profile("!migrate")
@RequiredArgsConstructor
public class OutboxDispatchJob {

    public static final int BATCH_LIMIT = 50;

    private final JobRunner jobRunner;
    private final OutboxRowProcessor rowProcessor;

    @Scheduled(fixedDelay = 60_000L)
    public int run() {
        return jobRunner.runAsActor(this::dispatchBatch);
    }

    public int dispatchBatch() {
        int processed = 0;
        java.util.Set<String> filesToCheck = new java.util.LinkedHashSet<>();
        while (processed < BATCH_LIMIT) {
            OutboxRowProcessor.ProcessResult res = rowProcessor.processNextDueEmail();
            if (!res.processed()) {
                break;
            }
            processed++;
            if (res.completedFileKey() != null) {
                filesToCheck.add(res.completedFileKey());
            }
        }
        for (String key : filesToCheck) {
            rowProcessor.cleanupUnusedAttachment(key);
        }
        int messagesProcessed = 0;
        while (messagesProcessed < BATCH_LIMIT) {
            if (!rowProcessor.processNextDueMessage()) {
                break;
            }
            messagesProcessed++;
            processed++;
        }
        return processed;
    }
}


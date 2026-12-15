package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.jobs.JobResult;
import com.shreenidhi.microfin.common.jobs.JobRunner;
import com.shreenidhi.microfin.common.time.AppTime;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Nightly scheduled job evaluating penalty charges across both loan schemas via {@link JobRunner}. */
@Slf4j
@Component
@RequiredArgsConstructor
public class PenaltyJob {

    public static final String JOB_NAME = "penalty-charge";
    private static final int PAGE_SIZE = 500;

    private final JobRunner jobRunner;
    private final PenaltyRepositories penaltyRepositories;
    private final PenaltyService penaltyService;
    private final Clock clock;

    @Scheduled(cron = "0 30 0 * * *", zone = "Asia/Kolkata")
    public JobResult run() {
        LocalDate today = AppTime.today(clock);
        return jobRunner.runOnce(JOB_NAME, today, () -> runForDate(today));
    }

    private int runForDate(LocalDate today) {
        int written = 0;
        List<String> failed = new ArrayList<>();
        for (LoanType loanType : List.of(LoanType.BUSINESS, LoanType.GROUP)) {
            int pageNum = 0;
            Page<Long> page;
            do {
                page = penaltyRepositories.openLoanIds(loanType, PageRequest.of(pageNum, PAGE_SIZE));
                for (Long loanId : page.getContent()) {
                    try {
                        written += penaltyService.chargeLoan(loanType, loanId, today);
                    } catch (RuntimeException ex) {
                        failed.add(loanType.name() + ":" + loanId);
                        log.warn("Penalty charge failed for loanType={} loanId={}: {}",
                            loanType, loanId, ex.getMessage());
                    }
                }
                pageNum++;
            } while (page.hasNext());
        }
        if (!failed.isEmpty()) {
            log.warn("Penalty job completed with {} failed loans: {}", failed.size(), failed);
        }
        return written;
    }
}

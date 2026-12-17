package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.jobs.JobRunner;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.domain.LoanAccountRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Nightly 01:00 IST loan status evaluation and {@code cached_outstanding} drift check (T-11 rules 21–23). */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoanStatusJob {

    public static final String JOB_NAME = "loan-status";
    private static final int PAGE_SIZE = 500;
    private static final int MAX_DRIFT_IDS = 50;

    private final JobRunner jobRunner;
    private final LedgerRepositories ledgerRepositories;
    private final LoanStatusService loanStatusService;
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    @Scheduled(cron = "0 0 1 * * *", zone = "Asia/Kolkata")
    public void run() {
        LocalDate runDate = AppTime.today(clock);
        jobRunner.runOnce(JOB_NAME, runDate, () -> runForDate(runDate));
    }

    int runForDate(LocalDate runDate) {
        int changes = 0;
        for (LoanType loanType : LoanType.values()) {
            changes += processSchema(loanType, runDate);
        }
        for (LoanType loanType : LoanType.values()) {
            checkDrift(loanType);
        }
        return changes;
    }

    private int processSchema(LoanType loanType, LocalDate runDate) {
        LoanAccountRepository<?> repo = ledgerRepositories.forType(loanType).accounts();
        int changes = 0;
        long afterId = 0L;
        while (true) {
            List<Long> ids = repo.findIdsByStatusInAndIdGreaterThanOrderById(
                LoanStatusEvaluator.OPEN_STATUSES,
                afterId,
                PageRequest.of(0, PAGE_SIZE)
            );
            if (ids.isEmpty()) {
                break;
            }
            for (Long loanId : ids) {
                try {
                    changes += loanStatusService.evaluateLoan(loanType, loanId, runDate);
                } catch (Exception ex) {
                    // Rule 22: loan id and exception class only; messages from other modules may carry PII
                    log.warn("Loan status evaluation skipped for {} loanId={} error={}",
                        loanType, loanId, ex.getClass().getSimpleName());
                }
            }
            afterId = ids.get(ids.size() - 1);
            if (ids.size() < PAGE_SIZE) {
                break;
            }
        }
        return changes;
    }

    private void checkDrift(LoanType loanType) {
        String schema = loanType == LoanType.BUSINESS ? "sn_business" : "sn_group";
        String sql = """
            SELECT a.id
              FROM %s.loan_account a
             WHERE a.status IN ('ACTIVE', 'OVERDUE', 'NPA')
               AND a.cached_outstanding <> (
                   COALESCE((SELECT SUM(i.amount_due - i.paid_amount)
                               FROM %s.loan_installment i
                              WHERE i.loan_id = a.id
                                AND i.status <> 'PAID'), 0)
                   + COALESCE((SELECT SUM(GREATEST(0, c.amount
                                  - COALESCE((SELECT SUM(al.amount)
                                                FROM %s.loan_allocation al
                                                JOIN %s.loan_receipt r ON r.id = al.receipt_id
                                               WHERE al.charge_id = c.id
                                                 AND r.status = 'POSTED'), 0)
                                  - COALESCE((SELECT SUM(ABS(w.amount))
                                                FROM %s.loan_charge w
                                               WHERE w.reverses_charge_id = c.id), 0)))
                                 FROM %s.loan_charge c
                                WHERE c.loan_id = a.id
                                  AND c.amount > 0), 0)
               )
             ORDER BY a.id ASC
             LIMIT 51
            """.formatted(schema, schema, schema, schema, schema, schema);
        List<Long> drifted = jdbc.queryForList(sql, java.util.Map.of(), Long.class);
        if (!drifted.isEmpty()) {
            String sample = drifted.stream()
                .limit(MAX_DRIFT_IDS)
                .map(String::valueOf)
                .collect(Collectors.joining(", "));
            log.warn("cached_outstanding drift: {} loans: {}", drifted.size(), sample);
        }
    }
}

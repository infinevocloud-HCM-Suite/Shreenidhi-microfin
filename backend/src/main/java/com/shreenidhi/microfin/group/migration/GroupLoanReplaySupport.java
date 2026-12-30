package com.shreenidhi.microfin.group.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asNullableBigDecimal;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asNullableRate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asString;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.firstDate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.firstPositive;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.maxDate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toBit;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLocalDate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toNullableInt;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.trimMax;
import static com.shreenidhi.microfin.ledger.migration.LedgerMigrationHelper.normalizePaymentMode;
import static com.shreenidhi.microfin.ledger.migration.LedgerMigrationHelper.resolveReceiptRef;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.migration.MigrationJdbcSupport;
import com.shreenidhi.microfin.common.migration.MigrationSkipException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.group.migration.GroupEventCollector.ReplayEvent;
import com.shreenidhi.microfin.group.migration.GroupEventCollector.ReplaySources;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.foreclosure.ForeclosureReplayCommand;
import com.shreenidhi.microfin.ledger.foreclosure.ForeclosureService;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.penalty.MigrationPenaltyCommand;
import com.shreenidhi.microfin.ledger.penalty.MigrationWaiverCommand;
import com.shreenidhi.microfin.ledger.penalty.PenaltyService;
import com.shreenidhi.microfin.ledger.posting.MigrationReceiptCommand;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.replay.ReplayLeniency;
import com.shreenidhi.microfin.ledger.posting.api.DuesResponse;
import com.shreenidhi.microfin.ledger.schedule.ScheduleRequest;
import com.shreenidhi.microfin.ledger.schedule.ScheduleResult;
import com.shreenidhi.microfin.ledger.schedule.ScheduleService;
import com.shreenidhi.microfin.ledger.status.LoanStatusService;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Replays one disbursed legacy group loan inside the caller's transaction using only ledger services
 * for money (T-14 rules 13–17). Events are gathered by {@link GroupEventCollector}.
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class GroupLoanReplaySupport {

    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport support;
    private final GroupEventCollector eventCollector;
    private final GroupLoanAccountRepository loanAccounts;
    private final LedgerRepositories ledgerRepositories;
    private final ScheduleService scheduleService;
    private final JournalService journalService;
    private final PenaltyService penaltyService;
    private final PostingService postingService;
    private final ForeclosureService foreclosureService;
    private final LoanStatusService loanStatusService;
    private final Clock clock;

    LoanMigrationOutcome replayLoan(
        long legacyId,
        String loanCode,
        Long targetAppId,
        Long targetMemberId,
        Long targetBranchId,
        String branchCode,
        Long productId,
        Map<String, Object> ml,
        String upperStatus,
        List<Map<String, Object>> disbRows,
        List<Map<String, Object>> emiRows,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode,
        Set<String> committedNonCashRefs,
        Set<String> pendingNonCashRefs,
        ReplaySources sources,
        Long runId
    ) {
        String legacyKey = "ML-" + legacyId;
        if (disbRows.isEmpty()) {
            throw new MigrationSkipException("LOAN_PREREQ_MISSING", "disbursement", "MISSING", "MISSING_DISBURSEMENT");
        }
        Map<String, Object> disb = disbRows.get(disbRows.size() - 1);
        BigDecimal principal = firstPositive(asNullableBigDecimal(disb.get("disbursed_amount")));
        if (principal == null) {
            throw new MigrationSkipException("LOAN_PREREQ_MISSING", "principal", "MISSING", "MISSING_PRINCIPAL");
        }
        LocalDate disbursedOn = firstDate(disb.get("disbursed_date"), disb.get("disbursement_date"));
        if (disbursedOn == null) {
            throw new MigrationSkipException("LOAN_PREREQ_MISSING", "disbursed_on", "MISSING", "MISSING_DISBURSED_DATE");
        }
        BigDecimal rate = asNullableRate(ml.get("interest_rate"));
        Integer tenure = toNullableInt(ml.get("tenure_months"));
        RepaymentFrequency frequency = GroupApplicationCopier.resolveFrequency(asString(ml.get("emi_frequency")));
        if (rate == null || tenure == null || frequency == null) {
            throw new MigrationSkipException("LOAN_PREREQ_MISSING", "terms", "MISSING", "MISSING_TERMS");
        }
        // The application row carries the terms the copier settled (rule 16: a one-time rate may have been converted).
        Map<String, Object> appTerms = jdbc.queryForMap(
            "SELECT rate_basis, interest_rate FROM sn_group.member_loan_application WHERE id = ?", targetAppId);
        RateBasis rateBasis = RateBasis.valueOf(String.valueOf(appTerms.get("rate_basis")));
        rate = asNullableRate(appTerms.get("interest_rate"));

        LocalDate firstDueDate = resolveFirstDueDate(emiRows);
        if (frequency != RepaymentFrequency.DAILY && firstDueDate == null) {
            throw new MigrationSkipException("LOAN_PREREQ_MISSING", "first_due_date", "MISSING", "FIRST_DUE_DATE_MISSING");
        }

        String loanNumber = trimMax("GL-" + branchCode + "-" + String.format("%06d", legacyId), 30);
        GroupLoanAccount account = new GroupLoanAccount();
        account.setApplicationId(targetAppId);
        account.setLoanNumber(loanNumber);
        account.setBorrowerId(targetMemberId);
        account.setBranchId(targetBranchId);
        account.setProductId(productId);
        account.setPrincipal(principal);
        account.setInterestRate(rate);
        account.setRateBasis(rateBasis);
        account.setInterestMethod(InterestMethod.FLAT);
        account.setTenureMonths(tenure);
        account.setRepaymentFrequency(frequency);
        account.setDisbursedOn(disbursedOn);
        account.setStartDate(disbursedOn.plusDays(1));
        account.setEndDate(disbursedOn.plusMonths(tenure));
        account.setPenaltyStartDate(null);
        account.setStatus(LoanStatus.ACTIVE);
        account.setStatusChangedAt(AppTime.now(clock));
        account.setMigratedFrom(String.valueOf(legacyId));
        GroupLoanAccount saved = loanAccounts.saveAndFlush(account);

        ScheduleRequest scheduleReq = new ScheduleRequest(
            principal, rate, rateBasis, InterestMethod.FLAT, tenure,
            frequency, disbursedOn, firstDueDate, false, false, null
        );
        ScheduleResult schedResult = scheduleService.write(LoanType.GROUP, saved.getId(), scheduleReq);
        saved.setTotalInterest(schedResult.interest().totalInterest());
        saved.setTotalReceivable(schedResult.interest().totalReceivable());
        saved.setInstalmentAmount(schedResult.instalmentAmount());
        saved.setInstalmentCount(schedResult.instalmentCount());
        saved.setStartDate(schedResult.startDate());
        saved.setEndDate(schedResult.endDate());
        loanAccounts.saveAndFlush(saved);

        compareLegacyEmis(runId, legacyKey, emiRows, ml, schedResult);

        String rawMode = asString(firstNonNull(disb, "payment_mode", "payment_method"));
        PaymentMode disbMode = normalizePaymentMode(rawMode == null ? "BANK_TRANSFER" : rawMode);
        journalService.postDisbursement(
            LoanType.GROUP, saved.getId(), principal,
            schedResult.interest().totalInterest(), disbMode, disbursedOn, "MIG-GDISB-" + legacyId
        );

        EventCounts counts = replayEvents(
            runId, legacyKey, loanCode, saved.getId(), disbursedOn, upperStatus,
            userMapByLegacyId, userMapByCode, committedNonCashRefs, pendingNonCashRefs, sources
        );

        boolean closed = finalizeStatus(saved.getId(), counts.lastEventDate());
        copyDisbursementRow(runId, legacyKey, targetAppId, saved.getId(), principal, disbursedOn,
            disbRows, disbMode, userMapByLegacyId, userMapByCode);
        support.upsertIdMap("GROUP_LOAN", legacyId, loanCode, "sn_group", "loan_account", saved.getId());
        return new LoanMigrationOutcome(
            schedResult.instalmentCount(), counts.charges(), counts.receipts(), counts.foreclosed(), closed
        );
    }

    private EventCounts replayEvents(
        Long runId,
        String legacyKey,
        String loanCode,
        Long loanId,
        LocalDate disbursedOn,
        String upperStatus,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode,
        Set<String> committedNonCashRefs,
        Set<String> pendingNonCashRefs,
        ReplaySources sources
    ) {
        List<ReplayEvent> events = eventCollector.collectEvents(runId, legacyKey, loanCode, upperStatus, sources);
        Map<String, Long> penaltyChargeIds = new HashMap<>();
        int charges = 0;
        int receipts = 0;
        boolean foreclosed = false;
        LocalDate lastDate = disbursedOn;

        for (ReplayEvent ev : events) {
            switch (ev.kind()) {
                case PENALTY_CHARGE -> {
                    LocalDate dt = ev.eventDate();
                    String period = ev.periodKey() != null ? trimMax(ev.periodKey(), 20) : dt.toString();
                    LoanChargeBase charge = penaltyService.replayCharge(LoanType.GROUP, new MigrationPenaltyCommand(
                        loanId, ev.amount(), dt, period, asString(ev.row().get("rem")), ev.key()
                    ));
                    penaltyChargeIds.put(ev.key(), charge.getId());
                    charges++;
                }
                case PENALTY_WAIVER -> {
                    Long chargeId = penaltyChargeIds.get(ev.key());
                    if (chargeId == null) {
                        throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "waiver", ev.key(), "WAIVER_MISSING_CHARGE");
                    }
                    Long approver = support.resolveStaffOrList(runId, "GROUP", legacyKey, "waiver_approved_by",
                        asString(ev.row().get("wby")), null, userMapByLegacyId, userMapByCode);
                    BigDecimal waiver = ReplayLeniency.fitWaiver(support, runId, "GROUP", legacyKey, ev.key(),
                        ev.amount(), penaltyService.replayOpenBalance(LoanType.GROUP, loanId, chargeId));
                    if (waiver == null) {
                        break;
                    }
                    penaltyService.replayWaiver(LoanType.GROUP, new MigrationWaiverCommand(
                        loanId, chargeId, waiver, ev.eventDate(), asString(ev.row().get("rem")), approver, ev.key()
                    ));
                    charges++;
                }
                case PAYMENT -> {
                    PaymentMode mode = normalizePaymentMode(asString(ev.row().get("md")));
                    String ref = resolveReceiptRef(mode, asString(ev.row().get("rf")), ev.sortId(),
                        committedNonCashRefs, pendingNonCashRefs);
                    Long collector = support.resolveStaffOrList(runId, "GROUP", legacyKey, "collected_by",
                        asString(ev.row().get("cb")), null, userMapByLegacyId, userMapByCode);
                    boolean emiOnly = toBit(ev.row().get("eo")) == 1;
                    String reqPrefix = ev.collectionFallback() ? "MIG-GCOL-" : "MIG-GRCPT-";
                    LocalDate receiptDate = ReplayLeniency.fitReceiptDate(support, runId, "GROUP", legacyKey,
                        ev.key(), ev.eventDate(), disbursedOn);
                    Dues dues = PostingSupport.computeCurrentDues(
                        ledgerRepositories.forType(LoanType.GROUP), loanId, receiptDate);
                    ReplayLeniency.FittedReceipt fit = ReplayLeniency.fitReceipt(support, runId, "GROUP", legacyKey,
                        ev.key(), ev.amount(), emiOnly, dues);
                    if (fit == null) {
                        break;
                    }
                    postingService.replay(LoanType.GROUP, new MigrationReceiptCommand(
                        loanId, reqPrefix + ev.sortId(), fit.amount(), mode.name(), ref, fit.emiOnly(),
                        receiptDate, collector, null, null, ev.key()
                    ));
                    receipts++;
                }
                case FORECLOSURE -> {
                    charges += eventCollector.replayForeclosurePenaltyWaivers(
                        runId, legacyKey, loanId, ev, userMapByLegacyId, userMapByCode);
                    PaymentMode mode = normalizePaymentMode(asString(ev.row().get("md")));
                    String ref = resolveReceiptRef(mode, asString(ev.row().get("rf")), 900000L + ev.sortId(),
                        committedNonCashRefs, pendingNonCashRefs);
                    Long approver = support.resolveStaffOrList(runId, "GROUP", legacyKey, "foreclosure_approved_by",
                        asString(ev.row().get("aby")), null, userMapByLegacyId, userMapByCode);
                    // T-14: the foreclosure row needs settlement = outstanding - rebate, so the rebate is derived from
                    // the ledger's outstanding; a differing legacy rebate or an over-settlement is listed (OPEN).
                    Dues fclDues = PostingSupport.computeCurrentDues(
                        ledgerRepositories.forType(LoanType.GROUP), loanId, ev.eventDate());
                    ReplayLeniency.FittedForeclosure fcl = ReplayLeniency.fitForeclosure(support, runId, "GROUP",
                        legacyKey, ev.key(), ev.amount(), asNullableBigDecimal(ev.row().get("reb_amt")), fclDues);
                    try {
                        foreclosureService.replay(LoanType.GROUP, new ForeclosureReplayCommand(
                            loanId, ev.eventDate(), fcl.settlement(), fcl.rebate(), mode.name(), ref,
                            trimMax(asString(ev.row().get("rem")), 500), approver, String.valueOf(ev.sortId())
                        ));
                    } catch (IllegalArgumentException | IllegalStateException ex) {
                        throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "foreclosure",
                            "FCL-" + ev.sortId(), "FORECLOSURE_REPLAY_REJECTED");
                    }
                    foreclosed = true;
                }
            }
            lastDate = maxDate(lastDate, ev.eventDate());
        }
        return new EventCounts(charges, receipts, foreclosed, lastDate);
    }

    private void compareLegacyEmis(
        Long runId,
        String legacyKey,
        List<Map<String, Object>> emiRows,
        Map<String, Object> ml,
        ScheduleResult schedResult
    ) {
        if (emiRows.isEmpty()) {
            return;
        }
        if (emiRows.size() != schedResult.instalmentCount()) {
            support.recordDiff(runId, "GROUP", "LOAN_EMI_DIFF", legacyKey, "instalment_count",
                String.valueOf(emiRows.size()), String.valueOf(schedResult.instalmentCount()), "COUNT_MISMATCH");
        }
        LocalDate legacyLastDue = null;
        for (Map<String, Object> r : emiRows) {
            LocalDate d = toLocalDate(r.get("due_date"));
            if (d != null && (legacyLastDue == null || d.isAfter(legacyLastDue))) {
                legacyLastDue = d;
            }
        }
        LocalDate newLastDue = schedResult.rows().isEmpty()
            ? null
            : schedResult.rows().get(schedResult.rows().size() - 1).dueDate();
        if (legacyLastDue != null && newLastDue != null && !legacyLastDue.equals(newLastDue)) {
            support.recordDiff(runId, "GROUP", "LOAN_EMI_DIFF", legacyKey, "last_due_date",
                legacyLastDue.toString(), newLastDue.toString(), "LAST_DUE_MISMATCH");
        }
        BigDecimal legacyTotal = asNullableBigDecimal(ml.get("total_payable_amount"));
        if (legacyTotal != null) {
            BigDecimal diff = legacyTotal.subtract(schedResult.interest().totalReceivable()).abs();
            if (diff.compareTo(new BigDecimal("0.01")) > 0) {
                support.recordDiff(runId, "GROUP", "LOAN_EMI_DIFF", legacyKey, "total_receivable",
                    legacyTotal.toPlainString(), schedResult.interest().totalReceivable().toPlainString(),
                    diff.toPlainString());
            }
        }
    }

    private void copyDisbursementRow(
        Long runId,
        String legacyKey,
        Long targetAppId,
        Long loanId,
        BigDecimal principal,
        LocalDate disbursedOn,
        List<Map<String, Object>> disbRows,
        PaymentMode disbMode,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode
    ) {
        for (int i = 0; i < Math.max(0, disbRows.size() - 1); i++) {
            support.recordDiff(runId, "GROUP", "DISBURSEMENT_EXTRA", legacyKey,
                "disb_row", "GDISB-" + disbRows.get(i).get("id"), "IGNORED", "SUPERSEDED_BY_LATEST");
        }
        Integer disbExists = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.disbursement WHERE application_id = ?", Integer.class, targetAppId);
        if (disbExists != null && disbExists > 0) {
            return;
        }
        Map<String, Object> disb = disbRows.get(disbRows.size() - 1);
        Long disbursedBy = support.resolveStaffOrList(runId, "GROUP", legacyKey, "disbursed_by",
            asString(disb.get("disbursed_by")), null, userMapByLegacyId, userMapByCode);
        String ref = trimMax(asString(firstNonNull(disb, "reference_number", "transaction_reference")), 80);
        jdbc.update(
            "INSERT INTO sn_group.disbursement "
                + "(application_id, loan_id, disbursed_amount, disbursed_on, mode, reference, "
                + "remarks, disbursed_by, migrated_from, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)",
            targetAppId, loanId, principal, Date.valueOf(disbursedOn), disbMode.name(), ref,
            trimMax(asString(disb.get("remarks")), 500), disbursedBy,
            String.valueOf(disb.get("id")), SystemUser.ID
        );
    }

    private boolean finalizeStatus(Long loanId, LocalDate lastEventDate) {
        GroupLoanAccount loan = loanAccounts.findById(loanId).orElseThrow();
        if (loan.getStatus() == LoanStatus.FORECLOSED || loan.getStatus() == LoanStatus.CLOSED) {
            return loan.getStatus() == LoanStatus.CLOSED;
        }
        DuesResponse dues = postingService.dues(LoanType.GROUP, loanId, AppTime.today(clock), null, false);
        if (dues.maxCollectible().compareTo(BigDecimal.ZERO) == 0) {
            loanStatusService.changeStatus(
                LoanType.GROUP, ledgerRepositories.forType(LoanType.GROUP), loan,
                LoanStatus.CLOSED, lastEventDate, SystemUser.ID, "Closed after migration replay", 0
            );
            return true;
        }
        return false;
    }

    private static LocalDate resolveFirstDueDate(List<Map<String, Object>> emiRows) {
        if (emiRows.isEmpty()) {
            return null;
        }
        Map<String, Object> first = emiRows.stream()
            .min(Comparator
                .comparingInt((Map<String, Object> r) -> Objects.requireNonNullElse(
                    toNullableInt(firstNonNull(r, "installment_no", "emi_number")), Integer.MAX_VALUE))
                .thenComparing(r -> Objects.requireNonNullElse(toLocalDate(r.get("due_date")), LocalDate.MAX))
                .thenComparingLong(r -> ((Number) r.get("id")).longValue()))
            .orElse(null);
        return first == null ? null : toLocalDate(first.get("due_date"));
    }

    private static Object firstNonNull(Map<String, Object> row, String... keys) {
        for (String k : keys) {
            if (row.get(k) != null) {
                return row.get(k);
            }
        }
        return null;
    }

    record EventCounts(int charges, int receipts, boolean foreclosed, LocalDate lastEventDate) { }

    record LoanMigrationOutcome(int installments, int charges, int receipts, boolean foreclosed, boolean closed) { }
}

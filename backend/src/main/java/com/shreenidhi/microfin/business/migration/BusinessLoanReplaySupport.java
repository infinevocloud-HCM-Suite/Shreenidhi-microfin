package com.shreenidhi.microfin.business.migration;

import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.asNullableBigDecimal;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.asString;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.normalizePaymentMode;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.toLocalDate;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.toLong;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.trimMax;

import com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.MigrationSkipException;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.foreclosure.ForeclosureReplayCommand;
import com.shreenidhi.microfin.ledger.foreclosure.ForeclosureService;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.penalty.MigrationPenaltyCommand;
import com.shreenidhi.microfin.ledger.penalty.MigrationWaiverCommand;
import com.shreenidhi.microfin.ledger.penalty.PenaltyService;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.MigrationReceiptCommand;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.posting.ReversalPostingService;
import com.shreenidhi.microfin.ledger.posting.api.DuesResponse;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.schedule.ScheduleRequest;
import com.shreenidhi.microfin.ledger.schedule.ScheduleResult;
import com.shreenidhi.microfin.ledger.schedule.ScheduleService;
import com.shreenidhi.microfin.ledger.status.LoanStatusService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Replays one disbursed legacy business loan inside the caller's transaction using only ledger services
 * for money (T-45 rules 9, 17, 18, 19). Nothing is guessed: a money event without a date, or a loan without
 * amount, date, rate, basis or tenure, throws {@link MigrationSkipException} and the loan is listed.
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class BusinessLoanReplaySupport {

    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport support;
    private final BusinessLoanLinkCopier linkCopier;
    private final BusinessLoanAccountRepository loanAccounts;
    private final LedgerRepositories ledgerRepositories;
    private final ScheduleService scheduleService;
    private final JournalService journalService;
    private final PenaltyService penaltyService;
    private final PostingService postingService;
    private final ReversalPostingService reversalPostingService;
    private final ForeclosureService foreclosureService;
    private final LoanStatusService loanStatusService;
    private final Clock clock;

    LoanMigrationOutcome replayLoan(
        long legacyAppId,
        Long targetAppId,
        Long targetCustomerId,
        Long targetBranchId,
        String branchCode,
        Long productId,
        Map<String, Object> app,
        Map<String, Object> sched,
        List<Map<String, Object>> disbRows,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode,
        Set<String> committedNonCashRefs,
        Set<String> pendingNonCashRefs,
        ReplaySources sources,
        Long runId
    ) {
        Map<String, Object> disb = disbRows.isEmpty() ? null : disbRows.get(disbRows.size() - 1);
        // Rule 9: the principal is the disbursed amount only; the requested amount on the application is never used.
        BigDecimal principal = firstPositive(
            disb != null ? asNullableBigDecimal(disb.get("disbursed_amount")) : null,
            sched != null ? asNullableBigDecimal(sched.get("disbursed_amount")) : null
        );
        if (principal == null) {
            throw new MigrationSkipException("LOAN_PREREQ_MISSING", "principal", "MISSING", "MISSING_PRINCIPAL");
        }
        LocalDate disbursedOn = firstDate(
            disb != null ? disb.get("disbursement_date") : null,
            sched != null ? sched.get("disbursed_date") : null
        );
        if (disbursedOn == null) {
            throw new MigrationSkipException("LOAN_PREREQ_MISSING", "disbursed_on", "MISSING", "MISSING_DISBURSED_DATE");
        }
        BigDecimal rate = BusinessStageCopier.resolveRate(sched, app);
        if (rate == null) {
            throw new MigrationSkipException("LOAN_PREREQ_MISSING", "interest_rate", "MISSING", "MISSING_RATE");
        }
        RateBasis rateBasis = BusinessStageCopier.resolveRateBasis(sched, app);
        if (rateBasis == null) {
            throw new MigrationSkipException("LOAN_PREREQ_MISSING", "interest_basis", "MISSING", "MISSING_RATE_BASIS");
        }
        Integer tenure = BusinessStageCopier.resolveTenure(sched, app);
        if (tenure == null) {
            throw new MigrationSkipException("LOAN_PREREQ_MISSING", "tenure_months", "MISSING", "MISSING_TENURE");
        }

        String loanNumber = trimMax("BL-" + branchCode + "-" + String.format("%06d", legacyAppId), 30);
        BusinessLoanAccount account = new BusinessLoanAccount();
        account.setApplicationId(targetAppId);
        account.setLoanNumber(loanNumber);
        account.setBorrowerId(targetCustomerId);
        account.setBranchId(targetBranchId);
        account.setProductId(productId);
        account.setPrincipal(principal);
        account.setInterestRate(rate);
        account.setRateBasis(rateBasis);
        account.setInterestMethod(InterestMethod.FLAT);
        account.setTenureMonths(tenure);
        account.setRepaymentFrequency(RepaymentFrequency.DAILY);
        account.setDisbursedOn(disbursedOn);
        account.setStartDate(disbursedOn.plusDays(1));
        account.setEndDate(disbursedOn.plusMonths(tenure));
        account.setPenaltyStartDate(null);
        account.setStatus(LoanStatus.ACTIVE);
        account.setStatusChangedAt(AppTime.now(clock));
        account.setMigratedFrom(String.valueOf(legacyAppId));
        BusinessLoanAccount saved = loanAccounts.saveAndFlush(account);

        ScheduleRequest scheduleReq = new ScheduleRequest(
            principal, rate, rateBasis, InterestMethod.FLAT, tenure,
            RepaymentFrequency.DAILY, disbursedOn, null, false, false, null
        );
        ScheduleResult schedResult = scheduleService.write(LoanType.BUSINESS, saved.getId(), scheduleReq);
        saved.setTotalInterest(schedResult.interest().totalInterest());
        saved.setTotalReceivable(schedResult.interest().totalReceivable());
        saved.setInstalmentAmount(schedResult.instalmentAmount());
        saved.setInstalmentCount(schedResult.instalmentCount());
        saved.setStartDate(schedResult.startDate());
        saved.setEndDate(schedResult.endDate());
        loanAccounts.saveAndFlush(saved);

        PaymentMode disbMode = normalizePaymentMode(disb != null ? asString(disb.get("payment_method")) : "BANK_TRANSFER");
        journalService.postDisbursement(
            LoanType.BUSINESS, saved.getId(), principal,
            schedResult.interest().totalInterest(), disbMode, disbursedOn, "MIG-DISB-" + legacyAppId
        );

        EventCounts counts = replayEvents(
            runId, legacyAppId, saved.getId(), disbursedOn, sched, userMapByLegacyId, userMapByCode,
            committedNonCashRefs, pendingNonCashRefs, sources
        );

        boolean closed = finalizeStatus(saved.getId(), counts.lastEventDate());
        linkCopier.copyDisbursementAndAssignments(
            runId, legacyAppId, targetAppId, saved.getId(), principal, disbursedOn,
            disbRows, disbMode, userMapByLegacyId, userMapByCode
        );
        support.upsertIdMap("BUSINESS_LOAN", legacyAppId, loanNumber, "sn_business", "loan_account", saved.getId());
        return new LoanMigrationOutcome(
            schedResult.instalmentCount(), counts.charges(), counts.receipts(), counts.reversals(),
            counts.foreclosed(), closed
        );
    }

    private List<ReplayEvent> collectEvents(long legacyAppId, Map<String, Object> sched, ReplaySources sources) {
        List<ReplayEvent> events = new ArrayList<>();

        List<Map<String, Object>> penalties = jdbc.queryForList(
            "SELECT id, penalty_amount, paid_amount, penalty_period, status, reason, create_date, update_date, update_by "
                + "FROM sn_legacy.penalty WHERE loan_application_id = ? ORDER BY id",
            legacyAppId);
        for (Map<String, Object> p : penalties) {
            BigDecimal penAmt = asNullableBigDecimal(p.get("penalty_amount"));
            if (penAmt == null || penAmt.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            long penId = toLong(p.get("id"));
            LocalDate chargedOn = toLocalDate(p.get("create_date"));
            if (chargedOn == null) {
                throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "penalty_date", "PEN-" + penId, "PENALTY_DATE_MISSING");
            }
            String status = String.valueOf(p.get("status")).toUpperCase(Locale.ROOT);
            boolean isWaived = status.contains("WAIVED");
            LocalDate waivedOn = toLocalDate(p.get("update_date"));
            if (isWaived && waivedOn == null) {
                throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "waiver_date", "PEN-" + penId, "WAIVER_DATE_MISSING");
            }
            BigDecimal paidAmt = asNullableBigDecimal(p.get("paid_amount"));
            if (paidAmt == null) {
                paidAmt = BigDecimal.ZERO;
            }
            if (isWaived && paidAmt.compareTo(BigDecimal.ZERO) > 0 && paidAmt.compareTo(penAmt) < 0) {
                // Partly paid, rest waived: one charge for the paid part and one charge + waiver for the rest.
                BigDecimal waivedAmt = Money.scale(penAmt.subtract(paidAmt));
                events.add(new ReplayEvent(chargedOn, 1, penId, EventKind.PENALTY_CHARGE, p, paidAmt, penId + "-P", "-P"));
                events.add(new ReplayEvent(chargedOn, 1, penId, EventKind.PENALTY_CHARGE, p, waivedAmt, penId + "-W", ""));
                events.add(new ReplayEvent(waivedOn, 2, penId, EventKind.PENALTY_WAIVER, p, waivedAmt, penId + "-W", ""));
            } else {
                events.add(new ReplayEvent(chargedOn, 1, penId, EventKind.PENALTY_CHARGE, p, penAmt, String.valueOf(penId), ""));
                if (isWaived) {
                    events.add(new ReplayEvent(waivedOn, 2, penId, EventKind.PENALTY_WAIVER, p, penAmt, String.valueOf(penId), ""));
                }
            }
        }

        String origTxnCol = sources.txnHasOriginalId() ? ", original_transaction_id" : "";
        List<Map<String, Object>> txns = jdbc.queryForList(
            "SELECT id, create_date, paid_amount, transaction_type, payment_method, reference_number, "
                + "collected_by_user_id, emi_only" + origTxnCol
                + " FROM sn_legacy.loan_transaction WHERE loan_application_id = ? ORDER BY create_date, id",
            legacyAppId);
        ReplayEvent lastPayment = null;
        boolean reversalAfterLastPayment = false;
        for (Map<String, Object> t : txns) {
            long txnId = toLong(t.get("id"));
            String type = String.valueOf(t.get("transaction_type")).trim().toUpperCase(Locale.ROOT);
            BigDecimal amt = asNullableBigDecimal(t.get("paid_amount"));
            if (amt == null || amt.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            LocalDate txnDate = toLocalDate(t.get("create_date"));
            if (txnDate == null) {
                throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "transaction_date", "TXN-" + txnId, "TXN_DATE_MISSING");
            }
            if ("PAYMENT_ADDED".equals(type)) {
                lastPayment = new ReplayEvent(txnDate, 3, txnId, EventKind.PAYMENT_ADDED, t, amt, String.valueOf(txnId), "");
                reversalAfterLastPayment = false;
                events.add(lastPayment);
            } else if ("PAYMENT_REVERSAL".equals(type)) {
                reversalAfterLastPayment = true;
                events.add(new ReplayEvent(txnDate, 4, txnId, EventKind.PAYMENT_REVERSAL, t, amt, String.valueOf(txnId), ""));
            }
        }

        // Legacy has no business foreclosure record (only a FORECLOSED status on loan_schedule). The last
        // payment is the settlement; the rebate is what the ledger still has outstanding at that date (rule 18).
        String legacyStatus = sched != null ? String.valueOf(sched.get("status")).trim().toUpperCase(Locale.ROOT) : "";
        if ("FORECLOSED".equals(legacyStatus)) {
            if (lastPayment == null) {
                throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "foreclosure", "NO_PAYMENT", "FORECLOSURE_DATA_MISSING");
            }
            if (reversalAfterLastPayment) {
                throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "foreclosure", "TXN-" + lastPayment.sortId(),
                    "FORECLOSURE_SETTLEMENT_AMBIGUOUS");
            }
            events.remove(lastPayment);
            events.add(new ReplayEvent(lastPayment.eventDate(), 5, lastPayment.sortId(), EventKind.FORECLOSURE,
                lastPayment.row(), lastPayment.amount(), "FCL-" + legacyAppId, ""));
        }

        events.sort(Comparator.comparing(ReplayEvent::eventDate)
            .thenComparingInt(ReplayEvent::typeOrder)
            .thenComparingLong(ReplayEvent::sortId));
        return events;
    }

    private EventCounts replayEvents(
        Long runId,
        long legacyAppId,
        Long loanId,
        LocalDate disbursedOn,
        Map<String, Object> sched,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode,
        Set<String> committedNonCashRefs,
        Set<String> pendingNonCashRefs,
        ReplaySources sources
    ) {
        String legacyKey = "APP-" + legacyAppId;
        List<ReplayEvent> events = collectEvents(legacyAppId, sched, sources);
        Map<String, Long> penaltyChargeIds = new HashMap<>();
        Map<Long, PostedTxn> receiptsByTxnId = new HashMap<>();
        List<PostedTxn> activeReceipts = new ArrayList<>();
        Set<Long> reversedReceiptIds = new HashSet<>();

        int charges = 0;
        int receipts = 0;
        int reversals = 0;
        boolean foreclosed = false;
        LocalDate lastDate = disbursedOn;

        for (ReplayEvent ev : events) {
            switch (ev.kind()) {
                case PENALTY_CHARGE -> {
                    String rawPeriod = trimMax(asString(ev.row().get("penalty_period")), 20);
                    String period = rawPeriod != null ? trimMax(rawPeriod + ev.periodSuffix(), 20) : null;
                    LoanChargeBase charge = penaltyService.replayCharge(LoanType.BUSINESS, new MigrationPenaltyCommand(
                        loanId, ev.amount(), ev.eventDate(), period, asString(ev.row().get("reason")), ev.key()
                    ));
                    penaltyChargeIds.put(ev.key(), charge.getId());
                    charges++;
                }
                case PENALTY_WAIVER -> {
                    Long chargeId = penaltyChargeIds.get(ev.key());
                    if (chargeId == null) {
                        throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "waiver", ev.key(), "WAIVER_MISSING_CHARGE");
                    }
                    Long approver = support.resolveStaffOrList(runId, legacyKey, "waiver_approved_by",
                        null, ev.row().get("update_by") == null ? null : String.valueOf(ev.row().get("update_by")),
                        userMapByLegacyId, userMapByCode);
                    penaltyService.replayWaiver(LoanType.BUSINESS, new MigrationWaiverCommand(
                        loanId, chargeId, ev.amount(), ev.eventDate(), asString(ev.row().get("reason")), approver, ev.key()
                    ));
                    charges++;
                }
                case PAYMENT_ADDED -> {
                    PaymentMode mode = normalizePaymentMode(asString(ev.row().get("payment_method")));
                    String ref = resolveReceiptRef(mode, asString(ev.row().get("reference_number")), ev.sortId(),
                        committedNonCashRefs, pendingNonCashRefs);
                    Long collector = support.resolveStaffOrList(runId, legacyKey, "collected_by",
                        asString(ev.row().get("collected_by_user_id")), null, userMapByLegacyId, userMapByCode);
                    boolean emiOnly = MigrationJdbcSupport.toBit(ev.row().get("emi_only")) == 1;
                    ReceiptResponse resp = postingService.replay(LoanType.BUSINESS, new MigrationReceiptCommand(
                        loanId, "MIG-RCPT-" + ev.sortId(), ev.amount(), mode.name(), ref, emiOnly,
                        ev.eventDate(), collector, null, null, ev.key()
                    ));
                    PostedTxn posted = new PostedTxn(ev.sortId(), resp.id(), ev.amount(), mode);
                    receiptsByTxnId.put(ev.sortId(), posted);
                    activeReceipts.add(posted);
                    receipts++;
                }
                case PAYMENT_REVERSAL -> {
                    PaymentMode mode = normalizePaymentMode(asString(ev.row().get("payment_method")));
                    PostedTxn orig = matchOriginalReceipt(ev.row(), ev.amount(), mode, sources,
                        receiptsByTxnId, activeReceipts, reversedReceiptIds);
                    if (orig == null) {
                        throw new MigrationSkipException("REVERSAL_NO_MATCH", "transaction_id",
                            "TXN-" + ev.sortId(), "REVERSAL_WITHOUT_PAYMENT");
                    }
                    reversalPostingService.replay(LoanType.BUSINESS, orig.receiptId(), ev.eventDate(),
                        "Legacy reversal TXN-" + ev.sortId(), ev.key());
                    reversedReceiptIds.add(orig.receiptId());
                    reversals++;
                }
                case FORECLOSURE -> {
                    replayForeclosure(runId, legacyKey, legacyAppId, loanId, ev, userMapByLegacyId, userMapByCode,
                        committedNonCashRefs, pendingNonCashRefs);
                    foreclosed = true;
                }
            }
            lastDate = maxDate(lastDate, ev.eventDate());
        }
        return new EventCounts(charges, receipts, reversals, foreclosed, lastDate);
    }

    private void replayForeclosure(
        Long runId,
        String legacyKey,
        long legacyAppId,
        Long loanId,
        ReplayEvent ev,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode,
        Set<String> committedNonCashRefs,
        Set<String> pendingNonCashRefs
    ) {
        LedgerRepositorySet repos = ledgerRepositories.forType(LoanType.BUSINESS);
        Dues dues = PostingSupport.computeCurrentDues(repos, loanId, ev.eventDate());
        BigDecimal outstanding = Money.scale(dues.maxCollectible());
        BigDecimal settlement = Money.scale(ev.amount());
        BigDecimal rebate = Money.scale(outstanding.subtract(settlement));
        if (rebate.compareTo(BigDecimal.ZERO) < 0) {
            throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "foreclosure", "TXN-" + ev.sortId(),
                "FORECLOSURE_SETTLEMENT_EXCEEDS_DUES");
        }
        PaymentMode mode = normalizePaymentMode(asString(ev.row().get("payment_method")));
        String ref = resolveReceiptRef(mode, asString(ev.row().get("reference_number")), ev.sortId(),
            committedNonCashRefs, pendingNonCashRefs);
        Long approver = support.resolveStaffOrList(runId, legacyKey, "foreclosure_approved_by",
            asString(ev.row().get("collected_by_user_id")), null, userMapByLegacyId, userMapByCode);
        try {
            foreclosureService.replay(LoanType.BUSINESS, new ForeclosureReplayCommand(
                loanId, ev.eventDate(), settlement, rebate, mode.name(), ref,
                "Legacy foreclosure, settled by TXN-" + ev.sortId(), approver, String.valueOf(legacyAppId)
            ));
        } catch (IllegalArgumentException ex) {
            // The ledger could not place the rebate against unpaid interest: listed, never forced.
            throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "foreclosure", "TXN-" + ev.sortId(),
                "FORECLOSURE_REBATE_EXCEEDS_INTEREST");
        }
    }

    private boolean finalizeStatus(Long loanId, LocalDate lastEventDate) {
        BusinessLoanAccount loan = loanAccounts.findById(loanId).orElseThrow();
        if (loan.getStatus() == LoanStatus.FORECLOSED || loan.getStatus() == LoanStatus.CLOSED) {
            return loan.getStatus() == LoanStatus.CLOSED;
        }
        DuesResponse dues = postingService.dues(LoanType.BUSINESS, loanId, AppTime.today(clock), null, false);
        if (dues.maxCollectible().compareTo(BigDecimal.ZERO) == 0) {
            loanStatusService.changeStatus(
                LoanType.BUSINESS, ledgerRepositories.forType(LoanType.BUSINESS), loan,
                LoanStatus.CLOSED, lastEventDate, SystemUser.ID, "Closed after migration replay", 0
            );
            return true;
        }
        return false;
    }

    ReplaySources probeSources() {
        return new ReplaySources(support.columnExists("sn_legacy", "loan_transaction", "original_transaction_id"));
    }

    private static PostedTxn matchOriginalReceipt(
        Map<String, Object> revRow,
        BigDecimal amt,
        PaymentMode mode,
        ReplaySources sources,
        Map<Long, PostedTxn> receiptsByTxnId,
        List<PostedTxn> activeReceipts,
        Set<Long> reversedReceiptIds
    ) {
        if (sources.txnHasOriginalId() && revRow.get("original_transaction_id") != null) {
            PostedTxn direct = receiptsByTxnId.get(toLong(revRow.get("original_transaction_id")));
            if (direct != null && !reversedReceiptIds.contains(direct.receiptId())) {
                return direct;
            }
            return null;
        }
        for (int i = activeReceipts.size() - 1; i >= 0; i--) {
            PostedTxn cand = activeReceipts.get(i);
            if (!reversedReceiptIds.contains(cand.receiptId())
                && cand.mode() == mode
                && cand.amount().compareTo(amt) == 0) {
                return cand;
            }
        }
        return null;
    }

    private static String resolveReceiptRef(
        PaymentMode mode,
        String rawRef,
        long id,
        Set<String> committedRefs,
        Set<String> pendingRefs
    ) {
        if (mode == PaymentMode.CASH) {
            return null;
        }
        String candidate = trimMax(rawRef, 50);
        if (candidate == null || committedRefs.contains(mode + "|" + candidate) || pendingRefs.contains(mode + "|" + candidate)) {
            candidate = "MIG-" + id;
        }
        pendingRefs.add(mode + "|" + candidate);
        return candidate;
    }

    private static BigDecimal firstPositive(BigDecimal... vals) {
        for (BigDecimal v : vals) {
            if (v != null && v.compareTo(BigDecimal.ZERO) > 0) {
                return v;
            }
        }
        return null;
    }

    private static LocalDate firstDate(Object... vals) {
        for (Object v : vals) {
            LocalDate d = toLocalDate(v);
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    private static LocalDate maxDate(LocalDate a, LocalDate b) {
        return b.isAfter(a) ? b : a;
    }

    enum EventKind { PENALTY_CHARGE, PENALTY_WAIVER, PAYMENT_ADDED, PAYMENT_REVERSAL, FORECLOSURE }

    record ReplayEvent(
        LocalDate eventDate, int typeOrder, long sortId, EventKind kind,
        Map<String, Object> row, BigDecimal amount, String key, String periodSuffix
    ) { }

    record PostedTxn(long legacyTxnId, Long receiptId, BigDecimal amount, PaymentMode mode) { }

    record EventCounts(int charges, int receipts, int reversals, boolean foreclosed, LocalDate lastEventDate) { }

    record ReplaySources(boolean txnHasOriginalId) { }

    record LoanMigrationOutcome(
        int installments, int charges, int receipts, int reversals, boolean foreclosed, boolean closed
    ) { }
}

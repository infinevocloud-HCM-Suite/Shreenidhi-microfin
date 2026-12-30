package com.shreenidhi.microfin.group.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asNullableBigDecimal;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asString;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLocalDate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.trimMax;
import static com.shreenidhi.microfin.group.migration.GroupStageRecordCopier.pickFirst;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.migration.MigrationJdbcSupport;
import com.shreenidhi.microfin.common.migration.MigrationSkipException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.penalty.MigrationWaiverCommand;
import com.shreenidhi.microfin.ledger.penalty.PenaltyRepositories;
import com.shreenidhi.microfin.ledger.penalty.PenaltyService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Probes legacy group ledger tables and collects/sorts money events ({@code loan_penalty},
 * {@code loan_collection_receipt}, receiptless {@code loan_collection}, and {@code loan_foreclosure})
 * in chronological replay order (T-14 rules 13, 15).
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class GroupEventCollector {

    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport support;
    private final LedgerRepositories ledgerRepositories;
    private final PenaltyRepositories penaltyRepositories;
    private final PenaltyService penaltyService;

    ReplaySources probeSources() {
        List<String> disbCols = support.tableExists("sn_legacy", "loan_disbursement")
            ? listColumns("loan_disbursement") : List.of();
        List<String> emiCols = support.tableExists("sn_legacy", "loan_emi")
            ? listColumns("loan_emi") : List.of();
        boolean pen = support.tableExists("sn_legacy", "loan_penalty");
        boolean rcpt = support.tableExists("sn_legacy", "loan_collection_receipt");
        boolean coll = support.tableExists("sn_legacy", "loan_collection");
        boolean fcl = support.tableExists("sn_legacy", "loan_foreclosure");
        return new ReplaySources(
            disbCols, emiCols,
            pen, pen ? listColumns("loan_penalty") : List.of(),
            rcpt, rcpt ? listColumns("loan_collection_receipt") : List.of(),
            coll, coll ? listColumns("loan_collection") : List.of(),
            fcl, fcl ? listColumns("loan_foreclosure") : List.of()
        );
    }

    Map<String, List<Map<String, Object>>> loadByMemberLoanKey(String table, List<String> cols, String orderBy) {
        Map<String, List<Map<String, Object>>> map = new HashMap<>();
        if (cols.isEmpty() || !cols.contains("member_loan_id")) {
            return map;
        }
        for (Map<String, Object> row : jdbc.queryForList("SELECT * FROM sn_legacy." + table + " ORDER BY " + orderBy)) {
            String key = trimMax(asString(row.get("member_loan_id")), 255);
            if (key != null) {
                map.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
            }
        }
        return map;
    }

    List<ReplayEvent> collectEvents(
        Long runId,
        String legacyKey,
        String loanCode,
        String upperStatus,
        ReplaySources sources
    ) {
        List<ReplayEvent> events = new ArrayList<>();
        if (sources.penaltyTableExists()) {
            collectPenalties(loanCode, sources.penaltyColumns(), events);
        }
        if (sources.receiptTableExists()) {
            collectReceipts(loanCode, sources.receiptColumns(), events);
        }
        if (sources.collectionTableExists()) {
            collectReceiptlessCollections(loanCode, sources.collectionColumns(), sources.receiptTableExists(), events);
        }
        if (sources.foreclosureTableExists()) {
            collectForeclosure(runId, legacyKey, loanCode, upperStatus, sources.foreclosureColumns(), events);
        }
        events.sort(Comparator.comparing(ReplayEvent::eventDate)
            .thenComparingInt(ReplayEvent::typeOrder)
            .thenComparingLong(ReplayEvent::sortId));
        return events;
    }

    int replayForeclosurePenaltyWaivers(
        Long runId,
        String legacyKey,
        Long loanId,
        ReplayEvent fclEv,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode
    ) {
        BigDecimal penWaived = asNullableBigDecimal(fclEv.row().get("pw_amt"));
        if (penWaived == null || penWaived.compareTo(BigDecimal.ZERO) <= 0) {
            return 0;
        }
        LedgerRepositorySet repos = ledgerRepositories.forType(LoanType.GROUP);
        List<? extends LoanChargeBase> allCharges = repos.charges().findByLoanIdOrderByChargedOnAscIdAsc(loanId);
        Map<Long, BigDecimal> paidByCharge = penaltyRepositories.paidByCharge(LoanType.GROUP, loanId);
        Map<Long, BigDecimal> waivedByCharge = new HashMap<>();
        for (LoanChargeBase c : allCharges) {
            if (c.getChargeType() == ChargeType.WAIVER && c.getReversesChargeId() != null) {
                waivedByCharge.merge(c.getReversesChargeId(), c.getAmount().abs(), BigDecimal::add);
            }
        }
        Long approver = support.resolveStaffOrList(runId, "GROUP", legacyKey, "foreclosure_approved_by",
            asString(fclEv.row().get("aby")), null, userMapByLegacyId, userMapByCode);
        BigDecimal remaining = Money.scale(penWaived);
        int waivedCount = 0;
        for (LoanChargeBase ch : allCharges) {
            if (ch.getChargeType() != ChargeType.PENALTY || remaining.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal paid = paidByCharge.getOrDefault(ch.getId(), BigDecimal.ZERO);
            BigDecimal waived = waivedByCharge.getOrDefault(ch.getId(), BigDecimal.ZERO);
            BigDecimal open = Money.scale(ch.getAmount().subtract(paid).subtract(waived));
            if (open.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal waiveNow = Money.scale(remaining.min(open));
            penaltyService.replayWaiver(LoanType.GROUP, new MigrationWaiverCommand(
                loanId, ch.getId(), waiveNow, fclEv.eventDate(), "Foreclosure penalty waiver",
                approver, "FCLW-" + fclEv.sortId() + "-" + ch.getId()
            ));
            remaining = Money.scale(remaining.subtract(waiveNow));
            waivedCount++;
        }
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "foreclosure_waiver",
                "FCL-" + fclEv.sortId(), "FORECLOSURE_WAIVER_EXCEEDS_PENALTY");
        }
        return waivedCount;
    }

    private void collectPenalties(String loanCode, List<String> pCols, List<ReplayEvent> events) {
        String dtCol = pickFirst(pCols, "calculated_date", "created_at", "penalty_date");
        String stCol = pickFirst(pCols, "penalty_status", "status");
        String paidCol = pickFirst(pCols, "paid_amount");
        String wdtCol = pickFirst(pCols, "waived_at", "waived_date", "updated_at");
        String wbyCol = pickFirst(pCols, "waived_by", "updated_by");
        String remCol = pickFirst(pCols, "waive_reason", "remarks", "reason");

        String sql = "SELECT id, penalty_amount"
            + (dtCol != null ? ", " + dtCol + " AS dt" : ", NULL AS dt")
            + (stCol != null ? ", " + stCol + " AS st" : ", NULL AS st")
            + (paidCol != null ? ", " + paidCol + " AS paid" : ", NULL AS paid")
            + (wdtCol != null ? ", " + wdtCol + " AS wdt" : ", NULL AS wdt")
            + (wbyCol != null ? ", " + wbyCol + " AS wby" : ", NULL AS wby")
            + (remCol != null ? ", " + remCol + " AS rem" : ", NULL AS rem")
            + " FROM sn_legacy.loan_penalty WHERE member_loan_id = ? ORDER BY id";

        for (Map<String, Object> p : jdbc.queryForList(sql, loanCode)) {
            BigDecimal penAmt = asNullableBigDecimal(p.get("penalty_amount"));
            if (penAmt == null || penAmt.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            long penId = ((Number) p.get("id")).longValue();
            LocalDate chargedOn = toLocalDate(p.get("dt"));
            if (chargedOn == null) {
                throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "penalty_date", "GPEN-" + penId, "PENALTY_DATE_MISSING");
            }
            String st = String.valueOf(p.get("st")).toUpperCase(Locale.ROOT);
            boolean waived = st.contains("WAIVED");
            LocalDate waivedOn = toLocalDate(p.get("wdt"));
            if (waived && waivedOn == null) {
                throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "waiver_date", "GPEN-" + penId, "WAIVER_DATE_MISSING");
            }
            BigDecimal paid = asNullableBigDecimal(p.get("paid"));
            if (paid == null) {
                paid = BigDecimal.ZERO;
            }
            String basePeriod = chargedOn.toString();
            // Spec §4 row 3: one PENALTY charge per legacy row; partial payment leaves (penAmt - paid) waived on it.
            events.add(new ReplayEvent(chargedOn, 1, penId, EventKind.PENALTY_CHARGE, p, penAmt, "GPEN-" + penId, basePeriod, false));
            if (waived) {
                BigDecimal waivedAmt = paid.compareTo(BigDecimal.ZERO) > 0 && paid.compareTo(penAmt) < 0
                    ? Money.scale(penAmt.subtract(paid))
                    : Money.scale(penAmt);
                events.add(new ReplayEvent(waivedOn, 2, penId, EventKind.PENALTY_WAIVER, p, waivedAmt, "GPEN-" + penId, basePeriod, false));
            }
        }
    }

    private void collectReceipts(String loanCode, List<String> rCols, List<ReplayEvent> events) {
        String amtCol = pickFirst(rCols, "total_amount", "amount");
        if (amtCol == null) {
            return;
        }
        String dtCol = pickFirst(rCols, "collection_date", "receipt_date", "created_at");
        String mdCol = pickFirst(rCols, "payment_mode", "payment_method");
        String rfCol = pickFirst(rCols, "reference_number", "payment_reference");
        String cbCol = pickFirst(rCols, "collected_by", "collected_by_user_id");
        String eoCol = pickFirst(rCols, "emi_only");

        String sql = "SELECT id, receipt_id, " + amtCol + " AS amt"
            + (dtCol != null ? ", " + dtCol + " AS dt" : ", NULL AS dt")
            + (mdCol != null ? ", " + mdCol + " AS md" : ", NULL AS md")
            + (rfCol != null ? ", " + rfCol + " AS rf" : ", NULL AS rf")
            + (cbCol != null ? ", " + cbCol + " AS cb" : ", NULL AS cb")
            + (eoCol != null ? ", " + eoCol + " AS eo" : ", 0 AS eo")
            + " FROM sn_legacy.loan_collection_receipt WHERE member_loan_id = ? ORDER BY id";

        for (Map<String, Object> r : jdbc.queryForList(sql, loanCode)) {
            BigDecimal amt = asNullableBigDecimal(r.get("amt"));
            if (amt == null || amt.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            long id = ((Number) r.get("id")).longValue();
            LocalDate dt = toLocalDate(r.get("dt"));
            if (dt == null) {
                throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "collection_date", "GRCPT-" + id, "TXN_DATE_MISSING");
            }
            String migFrom = trimMax(asString(r.get("receipt_id")), 50);
            if (migFrom == null) {
                migFrom = "GRCPT-" + id;
            }
            events.add(new ReplayEvent(dt, 3, id, EventKind.PAYMENT, r, amt, migFrom, null, false));
        }
    }

    private void collectReceiptlessCollections(
        String loanCode,
        List<String> cCols,
        boolean receiptTableExists,
        List<ReplayEvent> events
    ) {
        String amtCol = pickFirst(cCols, "collected_amount", "amount");
        if (amtCol == null) {
            return;
        }
        String recCol = pickFirst(cCols, "receipt_id");
        if (recCol == null && receiptTableExists) {
            Integer rcptCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sn_legacy.loan_collection_receipt WHERE member_loan_id = ?",
                Integer.class, loanCode);
            if (rcptCount != null && rcptCount > 0) {
                return;
            }
        }
        String dtCol = pickFirst(cCols, "collection_date", "collected_date", "created_at");
        String mdCol = pickFirst(cCols, "payment_mode", "payment_method");
        String rfCol = pickFirst(cCols, "reference_number");
        String cbCol = pickFirst(cCols, "collected_by");
        String eoCol = pickFirst(cCols, "emi_only");
        String filter = recCol != null ? " AND (" + recCol + " IS NULL OR " + recCol + " = '')" : "";

        String sql = "SELECT id, " + amtCol + " AS amt"
            + (dtCol != null ? ", " + dtCol + " AS dt" : ", NULL AS dt")
            + (mdCol != null ? ", " + mdCol + " AS md" : ", NULL AS md")
            + (rfCol != null ? ", " + rfCol + " AS rf" : ", NULL AS rf")
            + (cbCol != null ? ", " + cbCol + " AS cb" : ", NULL AS cb")
            + (eoCol != null ? ", " + eoCol + " AS eo" : ", 0 AS eo")
            + " FROM sn_legacy.loan_collection WHERE member_loan_id = ?" + filter + " ORDER BY id";

        for (Map<String, Object> c : jdbc.queryForList(sql, loanCode)) {
            BigDecimal amt = asNullableBigDecimal(c.get("amt"));
            if (amt == null || amt.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            long id = ((Number) c.get("id")).longValue();
            LocalDate dt = toLocalDate(c.get("dt"));
            if (dt == null) {
                throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "collection_date", "GCOL-" + id, "TXN_DATE_MISSING");
            }
            events.add(new ReplayEvent(dt, 3, id, EventKind.PAYMENT, c, amt, "GCOL-" + id, null, true));
        }
    }

    private void collectForeclosure(
        Long runId,
        String legacyKey,
        String loanCode,
        String upperStatus,
        List<String> fCols,
        List<ReplayEvent> events
    ) {
        String settleCol = pickFirst(fCols, "settlement_amount");
        String dtCol = pickFirst(fCols, "settlement_date");
        String rebCol = pickFirst(fCols, "rebate_amount");
        String pwCol = pickFirst(fCols, "penalty_waived_amount");
        String mdCol = pickFirst(fCols, "payment_mode", "payment_method");
        String rfCol = pickFirst(fCols, "reference_number", "payment_reference");
        String abyCol = pickFirst(fCols, "approved_by");
        String remCol = pickFirst(fCols, "remarks");

        String sql = "SELECT id"
            + (settleCol != null ? ", " + settleCol + " AS settle_amt" : ", NULL AS settle_amt")
            + (dtCol != null ? ", " + dtCol + " AS dt" : ", NULL AS dt")
            + (rebCol != null ? ", " + rebCol + " AS reb_amt" : ", 0 AS reb_amt")
            + (pwCol != null ? ", " + pwCol + " AS pw_amt" : ", 0 AS pw_amt")
            + (mdCol != null ? ", " + mdCol + " AS md" : ", NULL AS md")
            + (rfCol != null ? ", " + rfCol + " AS rf" : ", NULL AS rf")
            + (abyCol != null ? ", " + abyCol + " AS aby" : ", NULL AS aby")
            + (remCol != null ? ", " + remCol + " AS rem" : ", NULL AS rem")
            + " FROM sn_legacy.loan_foreclosure WHERE member_loan_id = ? ORDER BY id DESC";

        List<Map<String, Object>> fclRows = jdbc.queryForList(sql, loanCode);
        if (!"FORECLOSED".equals(upperStatus)) {
            for (Map<String, Object> f : fclRows) {
                support.recordDiff(runId, "GROUP", "FORECLOSURE_STATUS_MISMATCH", legacyKey,
                    "foreclosure", "FCL-" + f.get("id"), "SKIPPED", "LOAN_NOT_FORECLOSED");
            }
            return;
        }
        if (fclRows.isEmpty()) {
            throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "foreclosure", "MISSING", "FORECLOSURE_DATA_MISSING");
        }
        // Rows are ordered by id DESC: the latest row is replayed, older ones are listed (same as disbursement/fee extras).
        for (int i = 1; i < fclRows.size(); i++) {
            support.recordDiff(runId, "GROUP", "FORECLOSURE_EXTRA", legacyKey,
                "fcl_row", "GFCL-" + fclRows.get(i).get("id"), "IGNORED", "SUPERSEDED_BY_LATEST");
        }
        Map<String, Object> f = fclRows.get(0);
        long id = ((Number) f.get("id")).longValue();
        LocalDate dt = toLocalDate(f.get("dt"));
        BigDecimal settleAmt = asNullableBigDecimal(f.get("settle_amt"));
        if (dt == null || settleAmt == null || settleAmt.compareTo(BigDecimal.ZERO) <= 0) {
            throw new MigrationSkipException("LOAN_REPLAY_CONFLICT", "foreclosure", "FCL-" + id, "FORECLOSURE_DATA_MISSING");
        }
        events.add(new ReplayEvent(dt, 4, id, EventKind.FORECLOSURE, f, settleAmt, "GFCL-" + id, null, false));
    }

    private List<String> listColumns(String table) {
        return jdbc.queryForList(
            "SELECT LOWER(column_name) FROM information_schema.columns "
                + "WHERE table_schema = 'sn_legacy' AND table_name = ?",
            String.class, table);
    }

    enum EventKind { PENALTY_CHARGE, PENALTY_WAIVER, PAYMENT, FORECLOSURE }

    record ReplayEvent(
        LocalDate eventDate, int typeOrder, long sortId, EventKind kind,
        Map<String, Object> row, BigDecimal amount, String key, String periodKey, boolean collectionFallback
    ) { }

    record ReplaySources(
        List<String> disbColumns,
        List<String> emiColumns,
        boolean penaltyTableExists, List<String> penaltyColumns,
        boolean receiptTableExists, List<String> receiptColumns,
        boolean collectionTableExists, List<String> collectionColumns,
        boolean foreclosureTableExists, List<String> foreclosureColumns
    ) { }
}

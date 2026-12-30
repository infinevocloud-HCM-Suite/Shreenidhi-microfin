package com.shreenidhi.microfin.reports.query;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.reports.DownloadLogPort;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.reports.ReportCode;
import com.shreenidhi.microfin.reports.api.AuditorExportSummary;
import com.shreenidhi.microfin.reports.export.ColumnKind;
import com.shreenidhi.microfin.reports.export.ExportColumn;
import com.shreenidhi.microfin.reports.export.ExportDocument;
import com.shreenidhi.microfin.reports.export.ExportFormat;
import com.shreenidhi.microfin.reports.export.ExportResponses;
import com.shreenidhi.microfin.reports.export.ExportRow;
import com.shreenidhi.microfin.reports.export.ExportSheet;
import com.shreenidhi.microfin.reports.export.ReportExporter;
import com.shreenidhi.microfin.reports.query.AuditorExportQueries.SqlWithParams;
import com.shreenidhi.microfin.reports.query.ReportFilterValidator.DateRange;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Read-only auditor export service (T-56, decisions A1, A3, A6).
 * Reads exclusively via {@link ReportJdbc} inside a single {@code REPEATABLE READ} snapshot,
 * checks row caps before streaming or logging, logs immutably in {@code sn_core.report_download_log},
 * and streams branded XLSX/PDF via {@link ReportExporter}.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AuditorExportService {

    public static final int MAX_PDF_ROWS = ReportJdbc.MAX_EXPORT_ROWS;
    public static final int AUDITOR_MAX_XLSX_ROWS = 50_000;

    private static final DateTimeFormatter HEADER_DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter POSTED_AT_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");
    private static final BigDecimal ZERO = Money.scale(BigDecimal.ZERO);

    private static final List<ExportColumn> JOURNAL_COLUMNS = List.of(
        new ExportColumn("Entry ID", ColumnKind.INTEGER, 9),
        new ExportColumn("Entry Date", ColumnKind.DATE, 11),
        new ExportColumn("Entry Type", ColumnKind.TEXT, 13),
        new ExportColumn("Loan No", ColumnKind.TEXT, 14),
        new ExportColumn("Source Table", ColumnKind.TEXT, 14),
        new ExportColumn("Source ID", ColumnKind.INTEGER, 10),
        new ExportColumn("Account Code", ColumnKind.TEXT, 10),
        new ExportColumn("Account Name", ColumnKind.TEXT, 20),
        new ExportColumn("Account Type", ColumnKind.TEXT, 11),
        new ExportColumn("Direction", ColumnKind.TEXT, 9),
        new ExportColumn("Debit", ColumnKind.MONEY, 12),
        new ExportColumn("Credit", ColumnKind.MONEY, 12),
        new ExportColumn("Agent User ID", ColumnKind.TEXT, 11),
        new ExportColumn("Reversal Of Entry ID", ColumnKind.TEXT, 11),
        new ExportColumn("Description", ColumnKind.TEXT, 24),
        new ExportColumn("Memo", ColumnKind.TEXT, 20),
        new ExportColumn("Posted At (IST)", ColumnKind.TEXT, 18)
    );

    private static final List<ExportColumn> TRIAL_BALANCE_COLUMNS = List.of(
        new ExportColumn("Account Code", ColumnKind.TEXT, 12),
        new ExportColumn("Account Name", ColumnKind.TEXT, 28),
        new ExportColumn("Account Type", ColumnKind.TEXT, 13),
        new ExportColumn("Debit", ColumnKind.MONEY, 15),
        new ExportColumn("Credit", ColumnKind.MONEY, 15),
        new ExportColumn("Balance", ColumnKind.MONEY, 15)
    );

    private static final List<ExportColumn> LOAN_SUMMARY_COLUMNS = List.of(
        new ExportColumn("Loan No", ColumnKind.TEXT, 14),
        new ExportColumn("Borrower", ColumnKind.TEXT, 20),
        new ExportColumn("Branch", ColumnKind.TEXT, 14),
        new ExportColumn("Product", ColumnKind.TEXT, 14),
        new ExportColumn("Disbursed On", ColumnKind.DATE, 11),
        new ExportColumn("Closed On", ColumnKind.DATE, 11),
        new ExportColumn("Principal", ColumnKind.MONEY, 12),
        new ExportColumn("Schedule Total", ColumnKind.MONEY, 13),
        new ExportColumn("Paid Principal", ColumnKind.MONEY, 12),
        new ExportColumn("Paid Interest", ColumnKind.MONEY, 12),
        new ExportColumn("Paid Penalty", ColumnKind.MONEY, 12),
        new ExportColumn("Paid Fees", ColumnKind.MONEY, 12),
        new ExportColumn("Outstanding", ColumnKind.MONEY, 12),
        new ExportColumn("Penalty Due", ColumnKind.MONEY, 12),
        new ExportColumn("Status", ColumnKind.TEXT, 11),
        new ExportColumn("Migrated", ColumnKind.TEXT, 9)
    );

    private static final List<ExportColumn> RECEIPT_COLUMNS = List.of(
        new ExportColumn("Receipt No", ColumnKind.TEXT, 16),
        new ExportColumn("Loan No", ColumnKind.TEXT, 14),
        new ExportColumn("Receipt Date", ColumnKind.DATE, 11),
        new ExportColumn("Mode", ColumnKind.TEXT, 11),
        new ExportColumn("Status", ColumnKind.TEXT, 10),
        new ExportColumn("Amount", ColumnKind.MONEY, 12),
        new ExportColumn("Principal Paid", ColumnKind.MONEY, 12),
        new ExportColumn("Interest Paid", ColumnKind.MONEY, 12),
        new ExportColumn("Penalty Paid", ColumnKind.MONEY, 12),
        new ExportColumn("Fees Paid", ColumnKind.MONEY, 12),
        new ExportColumn("Other Paid", ColumnKind.MONEY, 12),
        new ExportColumn("EMI Only", ColumnKind.TEXT, 9),
        new ExportColumn("Collected By", ColumnKind.TEXT, 12),
        new ExportColumn("Reversal Of Receipt ID", ColumnKind.TEXT, 11),
        new ExportColumn("Reference", ColumnKind.TEXT, 18)
    );

    private static final List<ExportColumn> CHARGE_COLUMNS = List.of(
        new ExportColumn("Charge ID", ColumnKind.INTEGER, 10),
        new ExportColumn("Loan No", ColumnKind.TEXT, 14),
        new ExportColumn("Charged On", ColumnKind.DATE, 11),
        new ExportColumn("Charge Type", ColumnKind.TEXT, 13),
        new ExportColumn("Amount", ColumnKind.MONEY, 12),
        new ExportColumn("Reverses Charge ID", ColumnKind.TEXT, 14),
        new ExportColumn("Reason", ColumnKind.TEXT, 28)
    );

    private final ReportJdbc reportJdbc;
    private final BorrowerNamePort borrowerNamePort;
    private final BranchReadService branchReadService;
    private final ProductCatalog productCatalog;
    private final DownloadLogPort downloadLogPort;
    private final ReportExporter reportExporter;
    private final Clock clock;

    public AuditorExportSummary summary(
        CurrentUser user,
        LocalDate from,
        LocalDate to,
        LocalDate asOf,
        String rawEntryType,
        String rawAccountCode,
        String rawStatus
    ) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ReportScopeSupport.requireWorkspace(user);
        LocalDate today = AppTime.today(clock);
        DateRange range = ReportFilterValidator.validateLoanReportRange(from, to, today);
        LocalDate effectiveAsOf = ReportFilterValidator.validateAsOf(asOf, today);
        JournalEntryType entryType = parseEntryType(rawEntryType);
        LoanStatus status = ReportFilterValidator.parseStatus(rawStatus);
        String accountCode = normalizeAccountCode(rawAccountCode);

        return reportJdbc.inSnapshot(() -> {
            List<LedgerAccountRow> accounts = loadLedgerAccounts();
            validateAccountCodeExists(accountCode, accounts);
            long journalCount = queryCount(
                AuditorExportQueries.countJournalLines(loanType, range.from(), range.to(), entryType, accountCode));
            TrialBalanceData tb = loadTrialBalance(loanType, effectiveAsOf, accounts);
            long loanCount = queryCount(countLoansSql(loanType, range.to(), status));
            long receiptCount = queryCount(
                AuditorExportQueries.countReceipts(loanType, range.from(), range.to(), status));
            long chargeCount = queryCount(
                AuditorExportQueries.countCharges(loanType, range.from(), range.to(), status));

            return new AuditorExportSummary(
                range.from(),
                range.to(),
                effectiveAsOf,
                journalCount,
                tb.rows().size(),
                tb.difference().compareTo(ZERO) == 0,
                tb.difference(),
                loanCount,
                receiptCount,
                chargeCount);
        });
    }

    public void exportJournal(
        CurrentUser user,
        String rawFormat,
        LocalDate from,
        LocalDate to,
        String rawEntryType,
        String rawAccountCode,
        HttpServletResponse response
    ) throws IOException {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ReportScopeSupport.requireWorkspace(user);
        ExportFormat format = ExportFormat.parse(rawFormat);
        LocalDate today = AppTime.today(clock);
        DateRange range = ReportFilterValidator.validateLoanReportRange(from, to, today);
        JournalEntryType entryType = parseEntryType(rawEntryType);
        String accountCode = normalizeAccountCode(rawAccountCode);

        JournalExportData data = reportJdbc.inSnapshot(() -> {
            List<LedgerAccountRow> accounts = loadLedgerAccounts();
            validateAccountCodeExists(accountCode, accounts);
            long count = queryCount(
                AuditorExportQueries.countJournalLines(loanType, range.from(), range.to(), entryType, accountCode));
            enforceRowCap(format, count, "Journal");
            SqlWithParams q = AuditorExportQueries.journalLines(
                loanType, range.from(), range.to(), entryType, accountCode);
            BigDecimal[] totals = {ZERO, ZERO};
            List<ExportRow> rows = new ArrayList<>((int) Math.min(count, AUDITOR_MAX_XLSX_ROWS));
            reportJdbc.query(q.sql(), q.params(), (rs, rowNum) -> {
                String dir = rs.getString("direction");
                BigDecimal amount = Money.scale(FigureSql.money(rs, "amount"));
                boolean isDebit = Direction.DEBIT.name().equals(dir);
                BigDecimal debit = isDebit ? amount : ZERO;
                BigDecimal credit = isDebit ? ZERO : amount;
                totals[0] = totals[0].add(debit);
                totals[1] = totals[1].add(credit);
                String loanNo = rs.getString("loan_number");
                Long agentUserId = (Long) rs.getObject("agent_user_id");
                Long reversalOf = (Long) rs.getObject("reversal_of_entry_id");
                Timestamp postedAt = rs.getTimestamp("posted_at");
                String postedText = postedAt == null ? "" : postedAt.toLocalDateTime().format(POSTED_AT_FMT);
                rows.add(new ExportRow(0, Arrays.asList(
                    rs.getLong("entry_id"),
                    FigureSql.localDate(rs, "entry_date"),
                    rs.getString("entry_type"),
                    loanNo == null ? "—" : loanNo,
                    rs.getString("source_table"),
                    rs.getLong("source_id"),
                    rs.getString("account_code"),
                    rs.getString("account_name"),
                    rs.getString("account_type"),
                    dir,
                    debit,
                    credit,
                    agentUserId == null ? "" : String.valueOf(agentUserId),
                    reversalOf == null ? "" : String.valueOf(reversalOf),
                    nullToEmpty(rs.getString("description")),
                    nullToEmpty(rs.getString("memo")),
                    postedText)));
                return null;
            });
            return new JournalExportData(rows, Money.scale(totals[0]), Money.scale(totals[1]));
        });

        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("from", range.from().toString());
        filters.put("to", range.to().toString());
        if (entryType != null) {
            filters.put("entryType", entryType.name());
        }
        if (accountCode != null) {
            filters.put("accountCode", accountCode);
        }

        downloadLogPort.record(
            ReportCode.AUDITOR_JOURNAL.name(), loanType, format.name(), null, data.rows().size(), filters);

        String filterLine = "From " + range.from().format(HEADER_DATE_FMT)
            + " to " + range.to().format(HEADER_DATE_FMT)
            + (entryType != null ? " · Type: " + entryType.name() : "")
            + (accountCode != null ? " · Account: " + accountCode : "");

        ExportRow footer = new ExportRow(0, Arrays.asList(
            "", "", "Totals", "", "", "", "", "", "", "",
            data.totalDebit(), data.totalCredit(), "", "", "", "", ""));

        ExportDocument doc = new ExportDocument(
            ReportCode.AUDITOR_JOURNAL.title(),
            workspaceLabel(loanType),
            List.of(filterLine),
            true,
            List.of(new ExportSheet("Journal", JOURNAL_COLUMNS, sink -> data.rows().forEach(sink), footer)));

        String baseName = "auditor-journal-" + loanType.name().toLowerCase(Locale.ROOT)
            + "-" + range.from() + "-to-" + range.to();
        ExportResponses.prepare(response, format, baseName);
        reportExporter.write(format, doc, response.getOutputStream());
        log.info("Auditor export completed code={} format={} workspace={} from={} to={} rows={}",
            ReportCode.AUDITOR_JOURNAL, format, loanType, range.from(), range.to(), data.rows().size());
    }

    public void exportTrialBalance(
        CurrentUser user,
        String rawFormat,
        LocalDate asOf,
        HttpServletResponse response
    ) throws IOException {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ReportScopeSupport.requireWorkspace(user);
        ExportFormat format = ExportFormat.parse(rawFormat);
        LocalDate today = AppTime.today(clock);
        LocalDate effectiveAsOf = ReportFilterValidator.validateAsOf(asOf, today);

        TrialBalanceData tb = reportJdbc.inSnapshot(() -> {
            List<LedgerAccountRow> accounts = loadLedgerAccounts();
            return loadTrialBalance(loanType, effectiveAsOf, accounts);
        });

        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("asOf", effectiveAsOf.toString());
        downloadLogPort.record(
            ReportCode.AUDITOR_TRIAL_BALANCE.name(), loanType, format.name(), null, tb.rows().size(), filters);

        List<ExportRow> exportRows = tb.rows().stream()
            .map(r -> new ExportRow(0, Arrays.asList(
                r.code(), r.name(), r.accountType(), r.debit(), r.credit(), r.balance())))
            .toList();

        ExportRow footer = new ExportRow(0, Arrays.asList(
            "Totals",
            "Difference (Debit - Credit): " + tb.difference(),
            tb.difference().compareTo(ZERO) == 0 ? "BALANCED" : "UNBALANCED",
            tb.totalDebit(),
            tb.totalCredit(),
            tb.difference()));

        String filterLine = "As of " + effectiveAsOf.format(HEADER_DATE_FMT);
        ExportDocument doc = new ExportDocument(
            ReportCode.AUDITOR_TRIAL_BALANCE.title(),
            workspaceLabel(loanType),
            List.of(filterLine),
            false,
            List.of(new ExportSheet("Trial Balance", TRIAL_BALANCE_COLUMNS, sink -> exportRows.forEach(sink), footer)));

        String baseName = "auditor-trial-balance-" + loanType.name().toLowerCase(Locale.ROOT) + "-" + effectiveAsOf;
        ExportResponses.prepare(response, format, baseName);
        reportExporter.write(format, doc, response.getOutputStream());
        log.info("Auditor export completed code={} format={} workspace={} asOf={} rows={}",
            ReportCode.AUDITOR_TRIAL_BALANCE, format, loanType, effectiveAsOf, exportRows.size());
    }

    public void exportLoanStatements(
        CurrentUser user,
        String rawFormat,
        LocalDate from,
        LocalDate to,
        String rawStatus,
        HttpServletResponse response
    ) throws IOException {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ReportScopeSupport.requireWorkspace(user);
        ExportFormat format = ExportFormat.parse(rawFormat);
        LocalDate today = AppTime.today(clock);
        DateRange range = ReportFilterValidator.validateLoanReportRange(from, to, today);
        LoanStatus status = ReportFilterValidator.parseStatus(rawStatus);

        LoanPackRaw raw = reportJdbc.inSnapshot(() -> {
            long loanCount = queryCount(countLoansSql(loanType, range.to(), status));
            long receiptCount = queryCount(
                AuditorExportQueries.countReceipts(loanType, range.from(), range.to(), status));
            long chargeCount = queryCount(
                AuditorExportQueries.countCharges(loanType, range.from(), range.to(), status));
            enforceRowCap(format, loanCount, "Loan Summary");
            enforceRowCap(format, receiptCount, "Receipts");
            enforceRowCap(format, chargeCount, "Charges");

            SqlWithParams loanSql = AuditorExportQueries.loanSummaries(loanType, range.from(), range.to(), status);
            List<RawLoanSummary> loans = reportJdbc.query(loanSql.sql(), loanSql.params(), (rs, n) ->
                new RawLoanSummary(
                    rs.getString("loan_number"),
                    (Long) rs.getObject("borrower_id"),
                    (Long) rs.getObject("branch_id"),
                    (Long) rs.getObject("product_id"),
                    FigureSql.localDate(rs, "disbursed_on"),
                    FigureSql.localDate(rs, "closed_on"),
                    Money.scale(FigureSql.money(rs, "principal")),
                    Money.scale(FigureSql.money(rs, "schedule_total")),
                    Money.scale(FigureSql.money(rs, "paid_principal")),
                    Money.scale(FigureSql.money(rs, "paid_interest")),
                    Money.scale(FigureSql.money(rs, "paid_penalty")),
                    Money.scale(FigureSql.money(rs, "paid_fees")),
                    Money.scale(FigureSql.money(rs, "outstanding_to")),
                    Money.scale(FigureSql.money(rs, "penalty_due_to")),
                    rs.getString("status_to"),
                    rs.getBoolean("migrated")));

            SqlWithParams receiptSql = AuditorExportQueries.receipts(loanType, range.from(), range.to(), status);
            List<ExportRow> receipts = reportJdbc.query(receiptSql.sql(), receiptSql.params(), (rs, n) -> {
                Long reversalOf = (Long) rs.getObject("reverses_receipt_id");
                Long collectedBy = (Long) rs.getObject("collected_by");
                return new ExportRow(0, Arrays.asList(
                    rs.getString("receipt_number"),
                    rs.getString("loan_number"),
                    FigureSql.localDate(rs, "receipt_date"),
                    rs.getString("mode"),
                    rs.getString("status"),
                    Money.scale(FigureSql.money(rs, "amount")),
                    Money.scale(FigureSql.money(rs, "principal_paid")),
                    Money.scale(FigureSql.money(rs, "interest_paid")),
                    Money.scale(FigureSql.money(rs, "penalty_paid")),
                    Money.scale(FigureSql.money(rs, "fees_paid")),
                    Money.scale(FigureSql.money(rs, "other_paid")),
                    rs.getBoolean("emi_only") ? "Yes" : "No",
                    collectedBy == null ? "" : String.valueOf(collectedBy),
                    reversalOf == null ? "" : String.valueOf(reversalOf),
                    nullToEmpty(rs.getString("reference"))));
            });

            SqlWithParams chargeSql = AuditorExportQueries.charges(loanType, range.from(), range.to(), status);
            List<ExportRow> charges = reportJdbc.query(chargeSql.sql(), chargeSql.params(), (rs, n) -> {
                Long reversesId = (Long) rs.getObject("reverses_charge_id");
                return new ExportRow(0, Arrays.asList(
                    rs.getLong("id"),
                    rs.getString("loan_number"),
                    FigureSql.localDate(rs, "charged_on"),
                    rs.getString("charge_type"),
                    Money.scale(FigureSql.money(rs, "amount")),
                    reversesId == null ? "" : String.valueOf(reversesId),
                    nullToEmpty(rs.getString("reason"))));
            });

            return new LoanPackRaw(loans, receipts, charges);
        });

        Set<Long> borrowerIds = raw.loans().stream()
            .map(RawLoanSummary::borrowerId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
        Set<Long> branchIds = raw.loans().stream()
            .map(RawLoanSummary::branchId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
        Set<Long> productIds = raw.loans().stream()
            .map(RawLoanSummary::productId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());

        Map<Long, BorrowerSummary> borrowers = borrowerIds.isEmpty()
            ? Map.of()
            : borrowerNamePort.detailsOf(loanType, borrowerIds);
        Map<Long, String> branches = branchIds.isEmpty()
            ? Map.of()
            : branchReadService.namesOf(branchIds);
        Map<Long, String> products = new HashMap<>();
        for (Long pid : productIds) {
            ProductTerms terms = productCatalog.termsOf(pid);
            if (terms != null) {
                products.put(pid, terms.name());
            }
        }

        BigDecimal[] totals = {ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO};
        List<ExportRow> loanRows = new ArrayList<>(raw.loans().size());
        for (RawLoanSummary l : raw.loans()) {
            BorrowerSummary bs = l.borrowerId() == null ? null : borrowers.get(l.borrowerId());
            String borrowerName = bs == null ? "" : bs.name();
            String branchName = l.branchId() == null ? "" : branches.getOrDefault(l.branchId(), "Branch #" + l.branchId());
            String productName = l.productId() == null ? "" : products.getOrDefault(l.productId(), "Product #" + l.productId());
            totals[0] = totals[0].add(l.principal());
            totals[1] = totals[1].add(l.scheduleTotal());
            totals[2] = totals[2].add(l.paidPrincipal());
            totals[3] = totals[3].add(l.paidInterest());
            totals[4] = totals[4].add(l.paidPenalty());
            totals[5] = totals[5].add(l.paidFees());
            totals[6] = totals[6].add(l.outstanding());
            totals[7] = totals[7].add(l.penaltyDue());
            loanRows.add(new ExportRow(0, Arrays.asList(
                l.loanNumber(),
                borrowerName,
                branchName,
                productName,
                l.disbursedOn(),
                l.closedOn(),
                l.principal(),
                l.scheduleTotal(),
                l.paidPrincipal(),
                l.paidInterest(),
                l.paidPenalty(),
                l.paidFees(),
                l.outstanding(),
                l.penaltyDue(),
                l.status(),
                l.migrated() ? "Yes" : "No")));
        }

        ExportRow loanFooter = new ExportRow(0, Arrays.asList(
            "Totals", "", "", "", "", "",
            Money.scale(totals[0]), Money.scale(totals[1]), Money.scale(totals[2]), Money.scale(totals[3]),
            Money.scale(totals[4]), Money.scale(totals[5]), Money.scale(totals[6]), Money.scale(totals[7]),
            "", ""));

        int totalRows = loanRows.size() + raw.receipts().size() + raw.charges().size();
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("from", range.from().toString());
        filters.put("to", range.to().toString());
        if (status != null) {
            filters.put("status", status.name());
        }
        downloadLogPort.record(
            ReportCode.AUDITOR_LOAN_STATEMENTS.name(), loanType, format.name(), null, totalRows, filters);

        String filterLine = "From " + range.from().format(HEADER_DATE_FMT)
            + " to " + range.to().format(HEADER_DATE_FMT)
            + (status != null ? " · Status: " + status.name() : "");

        ExportDocument doc = new ExportDocument(
            ReportCode.AUDITOR_LOAN_STATEMENTS.title(),
            workspaceLabel(loanType),
            List.of(filterLine),
            true,
            List.of(
                new ExportSheet("Loan Summary", LOAN_SUMMARY_COLUMNS, sink -> loanRows.forEach(sink), loanFooter),
                new ExportSheet("Receipts", RECEIPT_COLUMNS, sink -> raw.receipts().forEach(sink), null),
                new ExportSheet("Charges", CHARGE_COLUMNS, sink -> raw.charges().forEach(sink), null)));

        String baseName = "auditor-loan-statements-" + loanType.name().toLowerCase(Locale.ROOT)
            + "-" + range.from() + "-to-" + range.to();
        ExportResponses.prepare(response, format, baseName);
        reportExporter.write(format, doc, response.getOutputStream());
        log.info("Auditor export completed code={} format={} workspace={} from={} to={} rows={}",
            ReportCode.AUDITOR_LOAN_STATEMENTS, format, loanType, range.from(), range.to(), totalRows);
    }

    static TrialBalanceResult computeTrialBalanceRows(
        List<LedgerAccountRow> accounts,
        Map<Long, BigDecimal> debits,
        Map<Long, BigDecimal> credits
    ) {
        BigDecimal totalDebit = ZERO;
        BigDecimal totalCredit = ZERO;
        List<TrialBalanceExportRow> rows = new ArrayList<>(accounts.size());
        for (LedgerAccountRow acc : accounts) {
            BigDecimal debit = Money.scale(debits.getOrDefault(acc.id(), ZERO));
            BigDecimal credit = Money.scale(credits.getOrDefault(acc.id(), ZERO));
            BigDecimal balance = ("ASSET".equals(acc.accountType()) || "EXPENSE".equals(acc.accountType()))
                ? Money.scale(debit.subtract(credit))
                : Money.scale(credit.subtract(debit));
            rows.add(new TrialBalanceExportRow(acc.code(), acc.name(), acc.accountType(), debit, credit, balance));
            totalDebit = totalDebit.add(debit);
            totalCredit = totalCredit.add(credit);
        }
        totalDebit = Money.scale(totalDebit);
        totalCredit = Money.scale(totalCredit);
        return new TrialBalanceResult(rows, totalDebit, totalCredit, Money.scale(totalDebit.subtract(totalCredit)));
    }

    static void enforceRowCap(ExportFormat format, long count, String sheetName) {
        int cap = format == ExportFormat.PDF ? MAX_PDF_ROWS : AUDITOR_MAX_XLSX_ROWS;
        if (count > cap) {
            throw new RuleViolationException(
                "EXPORT_LIMIT_EXCEEDED",
                sheetName + " export exceeds maximum of " + cap + " rows for " + format + " (" + count + ")");
        }
    }

    static JournalEntryType parseEntryType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return JournalEntryType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RuleViolationException("INVALID_FILTER", "Unsupported journal entry type: " + raw);
        }
    }

    static String normalizeAccountCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim().toUpperCase(Locale.ROOT);
    }

    static void validateAccountCodeExists(String accountCode, List<LedgerAccountRow> accounts) {
        if (accountCode == null) {
            return;
        }
        Set<String> validCodes = new HashSet<>();
        for (LedgerAccountRow acc : accounts) {
            validCodes.add(acc.code().toUpperCase(Locale.ROOT));
        }
        if (!validCodes.contains(accountCode)) {
            throw new RuleViolationException("INVALID_FILTER", "Unknown ledger account code: " + accountCode);
        }
    }

    private List<LedgerAccountRow> loadLedgerAccounts() {
        SqlWithParams q = AuditorExportQueries.ledgerAccounts();
        return reportJdbc.query(q.sql(), q.params(), (rs, n) ->
            new LedgerAccountRow(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("account_type")));
    }

    private TrialBalanceData loadTrialBalance(
        LoanType loanType,
        LocalDate asOf,
        List<LedgerAccountRow> accounts
    ) {
        SqlWithParams q = AuditorExportQueries.trialBalanceTotals(loanType, asOf);
        Map<Long, BigDecimal> debits = new HashMap<>();
        Map<Long, BigDecimal> credits = new HashMap<>();
        reportJdbc.query(q.sql(), q.params(), (rs, n) -> {
            long accountId = rs.getLong("account_id");
            String dir = rs.getString("direction");
            BigDecimal total = Money.scale(FigureSql.money(rs, "total"));
            if (Direction.DEBIT.name().equals(dir)) {
                debits.merge(accountId, total, BigDecimal::add);
            } else {
                credits.merge(accountId, total, BigDecimal::add);
            }
            return null;
        });
        TrialBalanceResult result = computeTrialBalanceRows(accounts, debits, credits);
        return new TrialBalanceData(result.rows(), result.totalDebit(), result.totalCredit(), result.difference());
    }

    private SqlWithParams countLoansSql(LoanType loanType, LocalDate to, LoanStatus status) {
        SqlWithParams idQuery = AuditorExportQueries.loanIdsMatching(loanType, to, status);
        String countSql = "SELECT COUNT(*) FROM (" + idQuery.sql() + ") x";
        return new SqlWithParams(countSql, idQuery.params());
    }

    private long queryCount(SqlWithParams q) {
        Long count = reportJdbc.queryForObject(q.sql(), q.params(), (rs, n) -> rs.getLong(1));
        return count == null ? 0L : count;
    }

    private static String workspaceLabel(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "Business Loans" : "Group Loans";
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    record LedgerAccountRow(long id, String code, String name, String accountType) {
    }

    record TrialBalanceExportRow(
        String code,
        String name,
        String accountType,
        BigDecimal debit,
        BigDecimal credit,
        BigDecimal balance
    ) {
    }

    record TrialBalanceResult(
        List<TrialBalanceExportRow> rows,
        BigDecimal totalDebit,
        BigDecimal totalCredit,
        BigDecimal difference
    ) {
    }

    private record TrialBalanceData(
        List<TrialBalanceExportRow> rows,
        BigDecimal totalDebit,
        BigDecimal totalCredit,
        BigDecimal difference
    ) {
    }

    private record JournalExportData(
        List<ExportRow> rows,
        BigDecimal totalDebit,
        BigDecimal totalCredit
    ) {
    }

    private record RawLoanSummary(
        String loanNumber,
        Long borrowerId,
        Long branchId,
        Long productId,
        LocalDate disbursedOn,
        LocalDate closedOn,
        BigDecimal principal,
        BigDecimal scheduleTotal,
        BigDecimal paidPrincipal,
        BigDecimal paidInterest,
        BigDecimal paidPenalty,
        BigDecimal paidFees,
        BigDecimal outstanding,
        BigDecimal penaltyDue,
        String status,
        boolean migrated
    ) {
    }

    private record LoanPackRaw(
        List<RawLoanSummary> loans,
        List<ExportRow> receipts,
        List<ExportRow> charges
    ) {
    }
}

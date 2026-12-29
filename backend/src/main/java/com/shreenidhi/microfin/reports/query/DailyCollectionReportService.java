package com.shreenidhi.microfin.reports.query;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.reports.DownloadLogPort;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.reports.ReportCode;
import com.shreenidhi.microfin.reports.ReportPermissions;
import com.shreenidhi.microfin.reports.api.DailyLoanRow;
import com.shreenidhi.microfin.reports.api.DailySummary;
import com.shreenidhi.microfin.reports.api.DailySummary.BranchDailySummary;
import com.shreenidhi.microfin.reports.api.MonthlyDuesSheet;
import com.shreenidhi.microfin.reports.api.MonthlyDuesSheet.MonthlyDuesRow;
import com.shreenidhi.microfin.reports.export.ColumnKind;
import com.shreenidhi.microfin.reports.export.ExportColumn;
import com.shreenidhi.microfin.reports.export.ExportDocument;
import com.shreenidhi.microfin.reports.export.ExportFormat;
import com.shreenidhi.microfin.reports.export.ExportResponses;
import com.shreenidhi.microfin.reports.export.ExportRow;
import com.shreenidhi.microfin.reports.export.ExportSheet;
import com.shreenidhi.microfin.reports.export.ReportExporter;
import com.shreenidhi.microfin.reports.query.ReportFilterValidator.PageSpec;
import com.shreenidhi.microfin.reports.query.ReportScopeSupport.ResolvedScope;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/** Query and 5-sheet export service for the Daily Collection Report (T-26 rule 7). */
@Service
@RequiredArgsConstructor
public class DailyCollectionReportService {

    private static final int MAX_MONTH_COLUMNS = 24;
    private static final String OLDER_KEY = "OLDER";
    private static final DateTimeFormatter HEADER_DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter EXPORT_MONTH_FMT = DateTimeFormatter.ofPattern("MMM-yyyy");

    private static final List<ExportColumn> SUMMARY_COLUMNS = List.of(
        new ExportColumn("Branch", ColumnKind.TEXT, 16),
        new ExportColumn("Funds Deployed", ColumnKind.MONEY, 13),
        new ExportColumn("Total Collected", ColumnKind.MONEY, 13),
        new ExportColumn("Outstanding", ColumnKind.MONEY, 13),
        new ExportColumn("Expected Today", ColumnKind.MONEY, 13),
        new ExportColumn("Collected Today", ColumnKind.MONEY, 13),
        new ExportColumn("EMI Today", ColumnKind.MONEY, 12),
        new ExportColumn("Penalty Today", ColumnKind.MONEY, 12),
        new ExportColumn("Fees Today", ColumnKind.MONEY, 11),
        new ExportColumn("Other Today", ColumnKind.MONEY, 11),
        new ExportColumn("Overdue", ColumnKind.MONEY, 13),
        new ExportColumn("Advance", ColumnKind.MONEY, 12),
        new ExportColumn("Month Expected", ColumnKind.MONEY, 13),
        new ExportColumn("Month Collected", ColumnKind.MONEY, 13),
        new ExportColumn("Month Shortfall", ColumnKind.MONEY, 13),
        new ExportColumn("Efficiency %", ColumnKind.TEXT, 10)
    );

    private static final List<ExportColumn> LOAN_DETAIL_COLUMNS = List.of(
        new ExportColumn("Loan No", ColumnKind.TEXT, 14),
        new ExportColumn("Borrower", ColumnKind.TEXT, 18),
        new ExportColumn("Branch", ColumnKind.TEXT, 14),
        new ExportColumn("Disbursed", ColumnKind.MONEY, 12),
        new ExportColumn("Today's EMI", ColumnKind.MONEY, 11),
        new ExportColumn("Today Paid", ColumnKind.MONEY, 11),
        new ExportColumn("Today EMI Paid", ColumnKind.MONEY, 12),
        new ExportColumn("Today Penalty", ColumnKind.MONEY, 12),
        new ExportColumn("EMI Only", ColumnKind.TEXT, 8),
        new ExportColumn("Total Paid", ColumnKind.MONEY, 12),
        new ExportColumn("Outstanding", ColumnKind.MONEY, 12),
        new ExportColumn("Overdue", ColumnKind.MONEY, 12),
        new ExportColumn("Advance", ColumnKind.MONEY, 11),
        new ExportColumn("Due Till Date", ColumnKind.MONEY, 12),
        new ExportColumn("Received Till Date", ColumnKind.MONEY, 13),
        new ExportColumn("Total Penalty Paid", ColumnKind.MONEY, 12),
        new ExportColumn("Total Penalty Due", ColumnKind.MONEY, 12),
        new ExportColumn("Status", ColumnKind.TEXT, 11),
        new ExportColumn("Last Collection", ColumnKind.DATE, 11),
        new ExportColumn("Migrated", ColumnKind.TEXT, 9)
    );

    private final ReportJdbc reportJdbc;
    private final ReportScopeSupport scopeSupport;
    private final BranchReadService branchReadService;
    private final BorrowerNamePort borrowerNamePort;
    private final DownloadLogPort downloadLogPort;
    private final ReportExporter reportExporter;
    private final Clock clock;

    public DailySummary summary(CurrentUser user, LocalDate rawAsOf, Long branchId) {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        LocalDate asOf = ReportFilterValidator.validateAsOf(rawAsOf, today);
        ResolvedScope scope = scopeSupport.resolveLoanLevel(
            user, ReportPermissions.DAILY_COLLECTION_VIEW, branchId, asOf);

        DailySummary summary = scope.empty()
            ? emptySummary(asOf)
            : reportJdbc.inSnapshot(() -> computeSummary(scope, asOf));

        downloadLogPort.record(
            ReportCode.DAILY_COLLECTION.name(),
            scope.loanType(),
            "SCREEN",
            branchId,
            summary.branches().size(),
            logFilters(asOf, branchId));
        return summary;
    }

    public Object sheet(
        CurrentUser user,
        String rawSheet,
        LocalDate rawAsOf,
        Long branchId,
        Integer page,
        Integer size
    ) {
        Objects.requireNonNull(user, "user must not be null");
        DailyCollectionSheet sheetType = DailyCollectionSheet.parse(rawSheet);
        LocalDate today = AppTime.today(clock);
        LocalDate asOf = ReportFilterValidator.validateAsOf(rawAsOf, today);
        PageSpec pageSpec = ReportFilterValidator.validatePage(page, size);
        ResolvedScope scope = scopeSupport.resolveLoanLevel(
            user, ReportPermissions.DAILY_COLLECTION_VIEW, branchId, asOf);

        if (scope.empty()) {
            if (sheetType == DailyCollectionSheet.LOAN_DETAILS) {
                return Page.empty(PageRequest.of(pageSpec.page(), pageSpec.size()));
            }
            return emptyMonthlySheet(pageSpec);
        }

        return reportJdbc.inSnapshot(() -> switch (sheetType) {
            case LOAN_DETAILS -> fetchLoanDetailsPage(scope, asOf, pageSpec);
            case MONTHLY_DUES -> buildMonthlySheet(
                fetchUnpaidBuckets(scope, asOf, MonthlyWindow.END_OF_MONTH), false, pageSpec);
            case DEFAULTERS_TILL_DATE -> buildMonthlySheet(
                fetchUnpaidBuckets(scope, asOf, MonthlyWindow.TILL_AS_OF), true, pageSpec);
            case PREVIOUS_MONTHS -> buildMonthlySheet(
                fetchUnpaidBuckets(scope, asOf, MonthlyWindow.BEFORE_AS_OF_MONTH), true, pageSpec);
        });
    }

    public void export(
        CurrentUser user,
        LocalDate rawAsOf,
        Long branchId,
        String rawFormat,
        HttpServletResponse response
    ) throws IOException {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        LocalDate asOf = ReportFilterValidator.validateAsOf(rawAsOf, today);
        ExportFormat format = ExportFormat.parse(rawFormat);
        ResolvedScope scope = scopeSupport.resolveLoanLevel(
            user, ReportPermissions.DAILY_COLLECTION_VIEW, branchId, asOf);

        WorkbookData workbook = scope.empty()
            ? emptyWorkbook(asOf)
            : reportJdbc.inSnapshot(() -> loadWorkbookData(scope, asOf));

        int maxRows = workbook.maxSheetRows();
        if (maxRows > ReportJdbc.MAX_EXPORT_ROWS) {
            throw new RuleViolationException(
                "EXPORT_LIMIT_EXCEEDED",
                "Export exceeds maximum of " + ReportJdbc.MAX_EXPORT_ROWS + " rows (" + maxRows + ")");
        }

        downloadLogPort.record(
            ReportCode.DAILY_COLLECTION.name(),
            scope.loanType(),
            format.name(),
            branchId,
            workbook.loanDetails().size(),
            logFilters(asOf, branchId));

        ExportDocument doc = toExportDocument(scope.loanType(), branchId, asOf, workbook);
        ExportResponses.prepare(response, format, ReportCode.DAILY_COLLECTION.fileSlug());
        reportExporter.write(format, doc, response.getOutputStream());
    }

    public ScheduledExportResult buildScheduledExport(LoanType loanType, Long branchId, LocalDate asOf) {
        ScopeFilter systemScope = ReportScopeSupport.systemAllScope(SystemUser.ID, branchId);
        ResolvedScope resolved = scopeSupport.resolveForScope(loanType, systemScope, branchId, asOf);
        WorkbookData workbook = resolved.empty()
            ? emptyWorkbook(asOf)
            : reportJdbc.inSnapshot(() -> loadWorkbookData(resolved, asOf));
        int maxRows = workbook.maxSheetRows();
        if (maxRows > ReportJdbc.MAX_EXPORT_ROWS) {
            throw new RuleViolationException(
                "EXPORT_LIMIT_EXCEEDED",
                "Export exceeds maximum of " + ReportJdbc.MAX_EXPORT_ROWS + " rows (" + maxRows + ")");
        }
        return new ScheduledExportResult(
            toExportDocument(loanType, branchId, asOf, workbook),
            workbook.loanDetails().size());
    }

    private DailySummary computeSummary(ResolvedScope scope, LocalDate asOf) {
        Map<String, Object> params = new LinkedHashMap<>();
        String schema = ReportJdbc.schemaOf(scope.loanType());
        LocalDate monthStart = asOf.withDayOfMonth(1);
        params.put("asOf", asOf);
        params.put("monthStart", monthStart);
        String loanWhere = "la.disbursed_on <= :asOf" + scope.loanPredicate("la", params);

        String template = """
            WITH base_loans AS (
                SELECT la.id AS loan_id, la.branch_id, la.principal,
                       (la.closed_on IS NOT NULL AND la.closed_on <= :asOf) AS is_closed
                  FROM {schema}.loan_account la
                 WHERE %s
            ),
            inst_paid AS (
                SELECT a.installment_id, COALESCE(SUM(a.amount), 0.00) AS paid_as_of
                  FROM {schema}.loan_allocation a
                  JOIN {schema}.loan_receipt r ON r.id = a.receipt_id
                 WHERE r.receipt_date <= :asOf
                   AND a.kind IN ('PRINCIPAL', 'INTEREST')
                   AND a.installment_id IS NOT NULL
                 GROUP BY a.installment_id
            ),
            inst_by_loan AS (
                SELECT b.loan_id,
                       COALESCE(SUM(i.amount_due), 0.00) AS total_due,
                       COALESCE(SUM(COALESCE(ip.paid_as_of, 0.00)), 0.00) AS total_paid_as_of,
                       COALESCE(SUM(CASE WHEN i.due_date = :asOf THEN i.amount_due ELSE 0.00 END), 0.00) AS expected_today,
                       COALESCE(SUM(CASE WHEN i.due_date BETWEEN :monthStart AND :asOf THEN i.amount_due ELSE 0.00 END), 0.00) AS month_expected,
                       COALESCE(SUM(CASE WHEN i.due_date <= :asOf THEN GREATEST(0, i.amount_due - COALESCE(ip.paid_as_of, 0.00)) ELSE 0.00 END), 0.00) AS raw_overdue,
                       COALESCE(SUM(CASE WHEN i.due_date > :asOf THEN COALESCE(ip.paid_as_of, 0.00) ELSE 0.00 END), 0.00) AS raw_advance
                  FROM base_loans b
                  JOIN {schema}.loan_installment i ON i.loan_id = b.loan_id
                  LEFT JOIN inst_paid ip ON ip.installment_id = i.id
                 GROUP BY b.loan_id
            ),
            receipt_by_loan AS (
                SELECT b.loan_id,
                       COALESCE(SUM(CASE WHEN a.kind IN ('PRINCIPAL', 'INTEREST') THEN a.amount ELSE 0.00 END), 0.00) AS total_collected,
                       COALESCE(SUM(CASE WHEN r.receipt_date BETWEEN :monthStart AND :asOf AND a.kind IN ('PRINCIPAL', 'INTEREST') THEN a.amount ELSE 0.00 END), 0.00) AS month_collected,
                       COALESCE(SUM(CASE WHEN r.receipt_date = :asOf THEN a.amount ELSE 0.00 END), 0.00) AS collected_today,
                       COALESCE(SUM(CASE WHEN r.receipt_date = :asOf AND a.kind IN ('PRINCIPAL', 'INTEREST') THEN a.amount ELSE 0.00 END), 0.00) AS emi_today,
                       COALESCE(SUM(CASE WHEN r.receipt_date = :asOf AND a.kind = 'PENALTY' THEN a.amount ELSE 0.00 END), 0.00) AS penalty_today,
                       COALESCE(SUM(CASE WHEN r.receipt_date = :asOf AND a.kind = 'FEE' THEN a.amount ELSE 0.00 END), 0.00) AS fee_today,
                       COALESCE(SUM(CASE WHEN r.receipt_date = :asOf AND a.kind = 'ADVANCE' THEN a.amount ELSE 0.00 END), 0.00) AS other_today
                  FROM base_loans b
                  JOIN {schema}.loan_receipt r ON r.loan_id = b.loan_id
                  JOIN {schema}.loan_allocation a ON a.receipt_id = r.id
                 WHERE r.receipt_date <= :asOf
                 GROUP BY b.loan_id
            )
            SELECT b.branch_id,
                   COALESCE(SUM(CASE WHEN NOT b.is_closed THEN b.principal ELSE 0.00 END), 0.00) AS funds_deployed,
                   COALESCE(SUM(COALESCE(rl.total_collected, 0.00)), 0.00) AS total_collected,
                   COALESCE(SUM(CASE WHEN NOT b.is_closed THEN GREATEST(0, COALESCE(il.total_due, 0.00) - COALESCE(il.total_paid_as_of, 0.00)) ELSE 0.00 END), 0.00) AS outstanding,
                   COALESCE(SUM(CASE WHEN NOT b.is_closed THEN COALESCE(il.expected_today, 0.00) ELSE 0.00 END), 0.00) AS expected_today,
                   COALESCE(SUM(COALESCE(rl.collected_today, 0.00)), 0.00) AS collected_today,
                   COALESCE(SUM(COALESCE(rl.emi_today, 0.00)), 0.00) AS emi_today,
                   COALESCE(SUM(COALESCE(rl.penalty_today, 0.00)), 0.00) AS penalty_today,
                   COALESCE(SUM(COALESCE(rl.fee_today, 0.00)), 0.00) AS fee_today,
                   COALESCE(SUM(COALESCE(rl.other_today, 0.00)), 0.00) AS other_today,
                   COALESCE(SUM(CASE WHEN NOT b.is_closed THEN COALESCE(il.raw_overdue, 0.00) ELSE 0.00 END), 0.00) AS overdue,
                   COALESCE(SUM(CASE WHEN NOT b.is_closed THEN COALESCE(il.raw_advance, 0.00) ELSE 0.00 END), 0.00) AS advance,
                   COALESCE(SUM(COALESCE(il.month_expected, 0.00)), 0.00) AS month_expected,
                   COALESCE(SUM(COALESCE(rl.month_collected, 0.00)), 0.00) AS month_collected
              FROM base_loans b
              LEFT JOIN inst_by_loan il ON il.loan_id = b.loan_id
              LEFT JOIN receipt_by_loan rl ON rl.loan_id = b.loan_id
             GROUP BY b.branch_id
             ORDER BY b.branch_id ASC
            """.formatted(loanWhere);

        List<BranchMetrics> rawBranches = reportJdbc.query(template.replace("{schema}", schema), params, (rs, rowNum) ->
            new BranchMetrics(
                rs.getLong("branch_id"),
                Money.scale(FigureSql.money(rs, "funds_deployed")),
                Money.scale(FigureSql.money(rs, "total_collected")),
                Money.scale(FigureSql.money(rs, "outstanding")),
                Money.scale(FigureSql.money(rs, "expected_today")),
                Money.scale(FigureSql.money(rs, "collected_today")),
                Money.scale(FigureSql.money(rs, "emi_today")),
                Money.scale(FigureSql.money(rs, "penalty_today")),
                Money.scale(FigureSql.money(rs, "fee_today")),
                Money.scale(FigureSql.money(rs, "other_today")),
                Money.scale(FigureSql.money(rs, "overdue")),
                Money.scale(FigureSql.money(rs, "advance")),
                Money.scale(FigureSql.money(rs, "month_expected")),
                Money.scale(FigureSql.money(rs, "month_collected"))));

        if (rawBranches.isEmpty()) {
            return emptySummary(asOf);
        }

        Set<Long> branchIds = new HashSet<>();
        for (BranchMetrics bm : rawBranches) {
            branchIds.add(bm.branchId());
        }
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);

        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        BigDecimal fundsDeployed = zero;
        BigDecimal totalCollected = zero;
        BigDecimal outstanding = zero;
        BigDecimal expectedToday = zero;
        BigDecimal collectedToday = zero;
        BigDecimal emiToday = zero;
        BigDecimal penaltyToday = zero;
        BigDecimal feeToday = zero;
        BigDecimal otherToday = zero;
        BigDecimal overdue = zero;
        BigDecimal advance = zero;
        BigDecimal monthExpected = zero;
        BigDecimal monthCollected = zero;

        List<BranchDailySummary> branchRows = new ArrayList<>(rawBranches.size());
        for (BranchMetrics bm : rawBranches) {
            BigDecimal mShortfall = bm.monthExpected().subtract(bm.monthCollected()).max(zero);
            branchRows.add(new BranchDailySummary(
                bm.branchId(),
                branchNames.getOrDefault(bm.branchId(), "Branch #" + bm.branchId()),
                bm.fundsDeployed(),
                bm.totalCollected(),
                bm.outstanding(),
                bm.expectedToday(),
                bm.collectedToday(),
                bm.emiToday(),
                bm.penaltyToday(),
                bm.feeToday(),
                bm.otherToday(),
                bm.overdue(),
                bm.advance(),
                bm.monthExpected(),
                bm.monthCollected(),
                Money.scale(mShortfall),
                EfficiencyCalculator.calculate(bm.emiToday(), bm.expectedToday())));

            fundsDeployed = fundsDeployed.add(bm.fundsDeployed());
            totalCollected = totalCollected.add(bm.totalCollected());
            outstanding = outstanding.add(bm.outstanding());
            expectedToday = expectedToday.add(bm.expectedToday());
            collectedToday = collectedToday.add(bm.collectedToday());
            emiToday = emiToday.add(bm.emiToday());
            penaltyToday = penaltyToday.add(bm.penaltyToday());
            feeToday = feeToday.add(bm.feeToday());
            otherToday = otherToday.add(bm.otherToday());
            overdue = overdue.add(bm.overdue());
            advance = advance.add(bm.advance());
            monthExpected = monthExpected.add(bm.monthExpected());
            monthCollected = monthCollected.add(bm.monthCollected());
        }
        branchRows.sort(Comparator.comparing(BranchDailySummary::branchName));

        BigDecimal totalShortfall = Money.scale(monthExpected.subtract(monthCollected).max(zero));
        return new DailySummary(
            asOf,
            Money.scale(fundsDeployed),
            Money.scale(totalCollected),
            Money.scale(outstanding),
            Money.scale(expectedToday),
            Money.scale(collectedToday),
            Money.scale(emiToday),
            Money.scale(penaltyToday),
            Money.scale(feeToday),
            Money.scale(otherToday),
            Money.scale(overdue),
            Money.scale(advance),
            Money.scale(monthExpected),
            Money.scale(monthCollected),
            totalShortfall,
            EfficiencyCalculator.calculate(emiToday, expectedToday),
            branchRows);
    }

    private Page<DailyLoanRow> fetchLoanDetailsPage(ResolvedScope scope, LocalDate asOf, PageSpec pageSpec) {
        List<DailyLoanRow> all = fetchAllLoanDetails(scope, asOf);
        if (all.isEmpty()) {
            return Page.empty(PageRequest.of(pageSpec.page(), pageSpec.size()));
        }
        int start = pageSpec.page() * pageSpec.size();
        if (start >= all.size()) {
            return new PageImpl<>(List.of(), PageRequest.of(pageSpec.page(), pageSpec.size()), all.size());
        }
        int end = Math.min(all.size(), start + pageSpec.size());
        return new PageImpl<>(all.subList(start, end), PageRequest.of(pageSpec.page(), pageSpec.size()), all.size());
    }

    private List<DailyLoanRow> fetchAllLoanDetails(ResolvedScope scope, LocalDate asOf) {
        Map<String, Object> params = new LinkedHashMap<>();
        String schema = ReportJdbc.schemaOf(scope.loanType());
        params.put("asOf", asOf);
        String loanWhere = """
            la.disbursed_on <= :asOf
            AND (
                la.closed_on IS NULL
                OR la.closed_on > :asOf
                OR EXISTS (
                    SELECT 1 FROM {schema}.loan_receipt r0
                     WHERE r0.loan_id = la.id AND r0.receipt_date = :asOf
                )
            )""".replace("{schema}", schema) + scope.loanPredicate("la", params);

        String template = """
            WITH base_loans AS (
                SELECT la.id AS loan_id, la.loan_number, la.borrower_id, la.branch_id,
                       la.principal, la.migrated_from,
                       (la.closed_on IS NOT NULL AND la.closed_on <= :asOf) AS is_closed,
                       %s AS status_as_of
                  FROM {schema}.loan_account la
                 WHERE %s
            ),
            inst_paid AS (
                SELECT a.installment_id, COALESCE(SUM(a.amount), 0.00) AS paid_as_of
                  FROM {schema}.loan_allocation a
                  JOIN {schema}.loan_receipt r ON r.id = a.receipt_id
                 WHERE r.receipt_date <= :asOf
                   AND a.kind IN ('PRINCIPAL', 'INTEREST')
                   AND a.installment_id IS NOT NULL
                 GROUP BY a.installment_id
            ),
            inst_by_loan AS (
                SELECT b.loan_id,
                       COALESCE(SUM(i.amount_due), 0.00) AS total_due,
                       COALESCE(SUM(COALESCE(ip.paid_as_of, 0.00)), 0.00) AS received_till_date,
                       COALESCE(SUM(CASE WHEN i.due_date = :asOf THEN i.amount_due ELSE 0.00 END), 0.00) AS today_emi,
                       COALESCE(SUM(CASE WHEN i.due_date <= :asOf THEN i.amount_due ELSE 0.00 END), 0.00) AS due_till_date,
                       COALESCE(SUM(CASE WHEN i.due_date <= :asOf THEN GREATEST(0, i.amount_due - COALESCE(ip.paid_as_of, 0.00)) ELSE 0.00 END), 0.00) AS raw_overdue,
                       COALESCE(SUM(CASE WHEN i.due_date > :asOf THEN COALESCE(ip.paid_as_of, 0.00) ELSE 0.00 END), 0.00) AS raw_advance
                  FROM base_loans b
                  JOIN {schema}.loan_installment i ON i.loan_id = b.loan_id
                  LEFT JOIN inst_paid ip ON ip.installment_id = i.id
                 GROUP BY b.loan_id
            ),
            alloc_by_loan AS (
                SELECT b.loan_id,
                       COALESCE(SUM(a.amount), 0.00) AS total_paid_all,
                       COALESCE(SUM(CASE WHEN a.kind = 'PENALTY' THEN a.amount ELSE 0.00 END), 0.00) AS total_penalty_paid,
                       COALESCE(SUM(CASE WHEN r.receipt_date = :asOf THEN a.amount ELSE 0.00 END), 0.00) AS today_paid,
                       COALESCE(SUM(CASE WHEN r.receipt_date = :asOf AND a.kind IN ('PRINCIPAL', 'INTEREST') THEN a.amount ELSE 0.00 END), 0.00) AS today_emi_paid,
                       COALESCE(SUM(CASE WHEN r.receipt_date = :asOf AND a.kind = 'PENALTY' THEN a.amount ELSE 0.00 END), 0.00) AS today_penalty_paid
                  FROM base_loans b
                  JOIN {schema}.loan_receipt r ON r.loan_id = b.loan_id
                  JOIN {schema}.loan_allocation a ON a.receipt_id = r.id
                 WHERE r.receipt_date <= :asOf
                 GROUP BY b.loan_id
            ),
            receipt_meta AS (
                SELECT b.loan_id,
                       MAX(r.receipt_date) AS last_collection_date,
                       MAX(CASE WHEN r.receipt_date = :asOf THEN r.emi_only ELSE 0 END) AS emi_only_flag
                  FROM base_loans b
                  JOIN {schema}.loan_receipt r ON r.loan_id = b.loan_id
                 WHERE r.receipt_date <= :asOf
                 GROUP BY b.loan_id
            ),
            charge_by_loan AS (
                SELECT b.loan_id,
                       COALESCE(SUM(CASE WHEN c.charge_type = 'PENALTY' THEN c.amount ELSE 0.00 END), 0.00) AS penalty_charged,
                       COALESCE(SUM(CASE WHEN c.charge_type = 'WAIVER' AND orig.charge_type = 'PENALTY' THEN -c.amount ELSE 0.00 END), 0.00) AS penalty_waived
                  FROM base_loans b
                  JOIN {schema}.loan_charge c ON c.loan_id = b.loan_id
                  LEFT JOIN {schema}.loan_charge orig ON orig.id = c.reverses_charge_id
                 WHERE c.charged_on <= :asOf
                 GROUP BY b.loan_id
            )
            SELECT b.loan_id, b.loan_number, b.borrower_id, b.branch_id, b.principal AS disbursed,
                   CASE WHEN b.is_closed THEN 0.00 ELSE COALESCE(il.today_emi, 0.00) END AS today_emi,
                   COALESCE(al.today_paid, 0.00) AS today_paid,
                   COALESCE(al.today_emi_paid, 0.00) AS today_emi_paid,
                   COALESCE(al.today_penalty_paid, 0.00) AS today_penalty_paid,
                   COALESCE(rm.emi_only_flag, 0) AS emi_only_flag,
                   COALESCE(al.total_paid_all, 0.00) AS total_paid,
                   CASE WHEN b.is_closed THEN 0.00 ELSE GREATEST(0, COALESCE(il.total_due, 0.00) - COALESCE(il.received_till_date, 0.00)) END AS outstanding,
                   CASE WHEN b.is_closed THEN 0.00 ELSE COALESCE(il.raw_overdue, 0.00) END AS overdue,
                   CASE WHEN b.is_closed THEN 0.00 ELSE COALESCE(il.raw_advance, 0.00) END AS advance,
                   COALESCE(il.due_till_date, 0.00) AS due_till_date,
                   COALESCE(il.received_till_date, 0.00) AS received_till_date,
                   COALESCE(al.total_penalty_paid, 0.00) AS total_penalty_paid,
                   GREATEST(0, COALESCE(cl.penalty_charged, 0.00) - COALESCE(cl.penalty_waived, 0.00) - COALESCE(al.total_penalty_paid, 0.00)) AS total_penalty_due,
                   b.status_as_of,
                   rm.last_collection_date,
                   (b.migrated_from IS NOT NULL) AS migrated
              FROM base_loans b
              LEFT JOIN inst_by_loan il ON il.loan_id = b.loan_id
              LEFT JOIN alloc_by_loan al ON al.loan_id = b.loan_id
              LEFT JOIN receipt_meta rm ON rm.loan_id = b.loan_id
              LEFT JOIN charge_by_loan cl ON cl.loan_id = b.loan_id
             ORDER BY b.loan_number ASC
            """.formatted(FigureSql.statusAsOfExpression("la", "asOf"), loanWhere);

        List<RawLoanDetail> raw = reportJdbc.query(template.replace("{schema}", schema), params, (rs, rowNum) ->
            new RawLoanDetail(
                rs.getLong("loan_id"),
                rs.getString("loan_number"),
                rs.getLong("borrower_id"),
                rs.getLong("branch_id"),
                Money.scale(FigureSql.money(rs, "disbursed")),
                Money.scale(FigureSql.money(rs, "today_emi")),
                Money.scale(FigureSql.money(rs, "today_paid")),
                Money.scale(FigureSql.money(rs, "today_emi_paid")),
                Money.scale(FigureSql.money(rs, "today_penalty_paid")),
                rs.getInt("emi_only_flag") == 1,
                Money.scale(FigureSql.money(rs, "total_paid")),
                Money.scale(FigureSql.money(rs, "outstanding")),
                Money.scale(FigureSql.money(rs, "overdue")),
                Money.scale(FigureSql.money(rs, "advance")),
                Money.scale(FigureSql.money(rs, "due_till_date")),
                Money.scale(FigureSql.money(rs, "received_till_date")),
                Money.scale(FigureSql.money(rs, "total_penalty_paid")),
                Money.scale(FigureSql.money(rs, "total_penalty_due")),
                LoanStatus.valueOf(rs.getString("status_as_of")),
                FigureSql.localDate(rs, "last_collection_date"),
                rs.getBoolean("migrated")));

        if (raw.isEmpty()) {
            return List.of();
        }
        Set<Long> borrowerIds = new HashSet<>();
        Set<Long> branchIds = new HashSet<>();
        for (RawLoanDetail r : raw) {
            borrowerIds.add(r.borrowerId());
            branchIds.add(r.branchId());
        }
        Map<Long, BorrowerSummary> borrowers = new HashMap<>();
        ReportJdbc.forEachChunk(borrowerIds, chunk -> borrowers.putAll(borrowerNamePort.detailsOf(scope.loanType(), chunk)));
        Map<Long, String> branches = branchReadService.namesOf(branchIds);

        List<DailyLoanRow> rows = new ArrayList<>(raw.size());
        for (RawLoanDetail r : raw) {
            BorrowerSummary bs = borrowers.get(r.borrowerId());
            String borrowerName = bs != null && bs.name() != null && !bs.name().isBlank() ? bs.name() : "—";
            rows.add(new DailyLoanRow(
                r.loanId(),
                r.loanNumber(),
                borrowerName,
                branches.getOrDefault(r.branchId(), "Branch #" + r.branchId()),
                r.disbursed(),
                r.todayEmi(),
                r.todayPaid(),
                r.todayEmiPaid(),
                r.todayPenaltyPaid(),
                r.emiOnly(),
                r.totalPaid(),
                r.outstanding(),
                r.overdue(),
                r.advance(),
                r.dueTillDate(),
                r.receivedTillDate(),
                r.totalPenaltyPaid(),
                r.totalPenaltyDue(),
                r.status(),
                r.lastCollectionDate(),
                r.migrated()));
        }
        return rows;
    }

    private List<UnpaidBucket> fetchUnpaidBuckets(ResolvedScope scope, LocalDate asOf, MonthlyWindow window) {
        Map<String, Object> params = new LinkedHashMap<>();
        String schema = ReportJdbc.schemaOf(scope.loanType());
        LocalDate endOfAsOfMonth = asOf.withDayOfMonth(asOf.lengthOfMonth());
        LocalDate startOfAsOfMonth = asOf.withDayOfMonth(1);
        LocalDate upperDue = switch (window) {
            case END_OF_MONTH -> endOfAsOfMonth;
            case TILL_AS_OF -> asOf;
            case BEFORE_AS_OF_MONTH -> startOfAsOfMonth.minusDays(1);
        };
        params.put("asOf", asOf);
        params.put("upperDue", upperDue);
        String loanWhere = "la.disbursed_on <= :asOf AND (la.closed_on IS NULL OR la.closed_on > :asOf)"
            + scope.loanPredicate("la", params);

        String template = """
            WITH base_loans AS (
                SELECT la.id AS loan_id, la.loan_number, la.borrower_id
                  FROM {schema}.loan_account la
                 WHERE %s
            ),
            inst_paid AS (
                SELECT a.installment_id, COALESCE(SUM(a.amount), 0.00) AS paid_as_of
                  FROM {schema}.loan_allocation a
                  JOIN {schema}.loan_receipt r ON r.id = a.receipt_id
                 WHERE r.receipt_date <= :asOf
                   AND a.kind IN ('PRINCIPAL', 'INTEREST')
                   AND a.installment_id IS NOT NULL
                 GROUP BY a.installment_id
            ),
            charge_by_loan AS (
                SELECT b.loan_id,
                       COALESCE(SUM(CASE WHEN c.charge_type = 'PENALTY' THEN c.amount ELSE 0.00 END), 0.00) AS penalty_charged,
                       COALESCE(SUM(CASE WHEN c.charge_type = 'WAIVER' AND orig.charge_type = 'PENALTY' THEN -c.amount ELSE 0.00 END), 0.00) AS penalty_waived
                  FROM base_loans b
                  JOIN {schema}.loan_charge c ON c.loan_id = b.loan_id
                  LEFT JOIN {schema}.loan_charge orig ON orig.id = c.reverses_charge_id
                 WHERE c.charged_on <= :asOf
                 GROUP BY b.loan_id
            ),
            penalty_paid_by_loan AS (
                SELECT b.loan_id,
                       COALESCE(SUM(a.amount), 0.00) AS penalty_paid
                  FROM base_loans b
                  JOIN {schema}.loan_receipt r ON r.loan_id = b.loan_id
                  JOIN {schema}.loan_allocation a ON a.receipt_id = r.id
                 WHERE r.receipt_date <= :asOf
                   AND a.kind = 'PENALTY'
                 GROUP BY b.loan_id
            )
            SELECT b.loan_id, b.loan_number, b.borrower_id,
                   DATE_FORMAT(i.due_date, '%%Y-%%m') AS ym,
                   SUM(GREATEST(0, i.amount_due - COALESCE(ip.paid_as_of, 0.00))) AS unpaid,
                   GREATEST(0, COALESCE(cl.penalty_charged, 0.00) - COALESCE(cl.penalty_waived, 0.00) - COALESCE(pp.penalty_paid, 0.00)) AS penalty_due
              FROM base_loans b
              JOIN {schema}.loan_installment i ON i.loan_id = b.loan_id
              LEFT JOIN inst_paid ip ON ip.installment_id = i.id
              LEFT JOIN charge_by_loan cl ON cl.loan_id = b.loan_id
              LEFT JOIN penalty_paid_by_loan pp ON pp.loan_id = b.loan_id
             WHERE i.due_date <= :upperDue
               AND i.amount_due > COALESCE(ip.paid_as_of, 0.00)
             GROUP BY b.loan_id, b.loan_number, b.borrower_id, DATE_FORMAT(i.due_date, '%%Y-%%m'),
                      cl.penalty_charged, cl.penalty_waived, pp.penalty_paid
             ORDER BY b.loan_number ASC, ym ASC
            """.formatted(loanWhere);

        List<RawUnpaidBucket> raw = reportJdbc.query(template.replace("{schema}", schema), params, (rs, rowNum) ->
            new RawUnpaidBucket(
                rs.getLong("loan_id"),
                rs.getString("loan_number"),
                rs.getLong("borrower_id"),
                rs.getString("ym"),
                Money.scale(FigureSql.money(rs, "unpaid")),
                Money.scale(FigureSql.money(rs, "penalty_due"))));

        if (raw.isEmpty()) {
            return List.of();
        }
        Set<Long> borrowerIds = new HashSet<>();
        for (RawUnpaidBucket r : raw) {
            borrowerIds.add(r.borrowerId());
        }
        Map<Long, BorrowerSummary> borrowers = new HashMap<>();
        ReportJdbc.forEachChunk(borrowerIds, chunk -> borrowers.putAll(borrowerNamePort.detailsOf(scope.loanType(), chunk)));

        List<UnpaidBucket> out = new ArrayList<>(raw.size());
        for (RawUnpaidBucket r : raw) {
            BorrowerSummary bs = borrowers.get(r.borrowerId());
            String borrowerName = bs != null && bs.name() != null && !bs.name().isBlank() ? bs.name() : "—";
            out.add(new UnpaidBucket(r.loanId(), r.loanNumber(), borrowerName, YearMonth.parse(r.ym()), r.unpaid(), r.penaltyDue()));
        }
        return out;
    }

    private WorkbookData loadWorkbookData(ResolvedScope scope, LocalDate asOf) {
        DailySummary summary = computeSummary(scope, asOf);
        List<DailyLoanRow> loanDetails = fetchAllLoanDetails(scope, asOf);

        // One query loads all unpaid buckets through the end of asOf's month + due_date, then slices all 3 monthly sheets.
        List<RawMonthlyInstalment> unpaidInstalments = fetchAllUnpaidInstalments(scope, asOf, loanDetails);
        LocalDate startOfAsOfMonth = asOf.withDayOfMonth(1);
        List<UnpaidBucket> monthlyDuesBuckets = toBuckets(unpaidInstalments, d -> true);
        List<UnpaidBucket> defaultersBuckets = toBuckets(unpaidInstalments, d -> !d.isAfter(asOf));
        List<UnpaidBucket> prevMonthsBuckets = toBuckets(unpaidInstalments, d -> d.isBefore(startOfAsOfMonth));

        MonthlyDuesSheet monthlyDues = buildMonthlySheet(monthlyDuesBuckets, false, null);
        MonthlyDuesSheet defaultersTillDate = buildMonthlySheet(defaultersBuckets, true, null);
        MonthlyDuesSheet prevMonths = buildMonthlySheet(prevMonthsBuckets, true, null);
        return new WorkbookData(summary, loanDetails, monthlyDues, defaultersTillDate, prevMonths);
    }

    private List<RawMonthlyInstalment> fetchAllUnpaidInstalments(
        ResolvedScope scope,
        LocalDate asOf,
        List<DailyLoanRow> loanDetails
    ) {
        Map<String, Object> params = new LinkedHashMap<>();
        String schema = ReportJdbc.schemaOf(scope.loanType());
        LocalDate endOfMonth = asOf.withDayOfMonth(asOf.lengthOfMonth());
        params.put("asOf", asOf);
        params.put("endOfMonth", endOfMonth);
        String loanWhere = "la.disbursed_on <= :asOf AND (la.closed_on IS NULL OR la.closed_on > :asOf)"
            + scope.loanPredicate("la", params);

        Map<Long, DailyLoanRow> detailByLoan = new HashMap<>(loanDetails.size());
        for (DailyLoanRow d : loanDetails) {
            detailByLoan.put(d.loanId(), d);
        }

        String template = """
            WITH base_loans AS (
                SELECT la.id AS loan_id, la.loan_number, la.borrower_id
                  FROM {schema}.loan_account la
                 WHERE %s
            ),
            inst_paid AS (
                SELECT a.installment_id, COALESCE(SUM(a.amount), 0.00) AS paid_as_of
                  FROM {schema}.loan_allocation a
                  JOIN {schema}.loan_receipt r ON r.id = a.receipt_id
                 WHERE r.receipt_date <= :asOf
                   AND a.kind IN ('PRINCIPAL', 'INTEREST')
                   AND a.installment_id IS NOT NULL
                 GROUP BY a.installment_id
            )
            SELECT b.loan_id, b.loan_number, b.borrower_id, i.due_date,
                   GREATEST(0, i.amount_due - COALESCE(ip.paid_as_of, 0.00)) AS unpaid
              FROM base_loans b
              JOIN {schema}.loan_installment i ON i.loan_id = b.loan_id
              LEFT JOIN inst_paid ip ON ip.installment_id = i.id
             WHERE i.due_date <= :endOfMonth
               AND i.amount_due > COALESCE(ip.paid_as_of, 0.00)
             ORDER BY b.loan_number ASC, i.due_date ASC
            """.formatted(loanWhere);

        List<RawMonthlyRow> raw = reportJdbc.query(template.replace("{schema}", schema), params, (rs, rowNum) ->
            new RawMonthlyRow(
                rs.getLong("loan_id"),
                rs.getString("loan_number"),
                rs.getLong("borrower_id"),
                FigureSql.localDate(rs, "due_date"),
                Money.scale(FigureSql.money(rs, "unpaid"))));

        if (raw.isEmpty()) {
            return List.of();
        }
        Set<Long> missingBorrowers = new HashSet<>();
        for (RawMonthlyRow r : raw) {
            if (!detailByLoan.containsKey(r.loanId())) {
                missingBorrowers.add(r.borrowerId());
            }
        }
        Map<Long, BorrowerSummary> extraBorrowers = new HashMap<>();
        ReportJdbc.forEachChunk(missingBorrowers, chunk -> extraBorrowers.putAll(borrowerNamePort.detailsOf(scope.loanType(), chunk)));

        List<RawMonthlyInstalment> out = new ArrayList<>(raw.size());
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        for (RawMonthlyRow r : raw) {
            DailyLoanRow dl = detailByLoan.get(r.loanId());
            String name = dl != null ? dl.borrowerName() : resolveBorrowerName(extraBorrowers.get(r.borrowerId()));
            BigDecimal penaltyDue = dl != null ? dl.totalPenaltyDue() : zero;
            out.add(new RawMonthlyInstalment(r.loanId(), r.loanNumber(), name, r.dueDate(), r.unpaid(), penaltyDue));
        }
        return out;
    }

    private static List<UnpaidBucket> toBuckets(
        List<RawMonthlyInstalment> rows,
        java.util.function.Predicate<LocalDate> dateFilter
    ) {
        record LoanYmKey(Long loanId, YearMonth ym) {
        }
        Map<LoanYmKey, UnpaidBucket> grouped = new LinkedHashMap<>();
        for (RawMonthlyInstalment r : rows) {
            if (!dateFilter.test(r.dueDate())) {
                continue;
            }
            YearMonth ym = YearMonth.from(r.dueDate());
            LoanYmKey key = new LoanYmKey(r.loanId(), ym);
            grouped.merge(
                key,
                new UnpaidBucket(r.loanId(), r.loanNumber(), r.borrowerName(), ym, r.unpaid(), r.penaltyDue()),
                (a, b) -> new UnpaidBucket(
                    a.loanId(), a.loanNumber(), a.borrowerName(), a.ym(),
                    a.unpaid().add(b.unpaid()), a.penaltyDue()));
        }
        return new ArrayList<>(grouped.values());
    }

    private MonthlyDuesSheet buildMonthlySheet(
        List<UnpaidBucket> buckets,
        boolean includePenalty,
        PageSpec pageSpec
    ) {
        if (buckets.isEmpty()) {
            int p = pageSpec == null ? 0 : pageSpec.page();
            int s = pageSpec == null ? 20 : pageSpec.size();
            return new MonthlyDuesSheet(List.of(), List.of(), Map.of(),
                includePenalty ? Money.scale(BigDecimal.ZERO) : null,
                Money.scale(BigDecimal.ZERO), p, s, 0L);
        }

        TreeSet<YearMonth> allMonths = new TreeSet<>();
        for (UnpaidBucket b : buckets) {
            if (b.unpaid().compareTo(BigDecimal.ZERO) > 0) {
                allMonths.add(b.ym());
            }
        }
        if (allMonths.isEmpty()) {
            int p = pageSpec == null ? 0 : pageSpec.page();
            int s = pageSpec == null ? 20 : pageSpec.size();
            return new MonthlyDuesSheet(List.of(), List.of(), Map.of(),
                includePenalty ? Money.scale(BigDecimal.ZERO) : null,
                Money.scale(BigDecimal.ZERO), p, s, 0L);
        }

        List<YearMonth> sortedMonths = new ArrayList<>(allMonths);
        Set<YearMonth> recentSet;
        boolean hasOlder;
        if (sortedMonths.size() > MAX_MONTH_COLUMNS) {
            int cut = sortedMonths.size() - MAX_MONTH_COLUMNS;
            recentSet = new HashSet<>(sortedMonths.subList(cut, sortedMonths.size()));
            hasOlder = true;
        } else {
            recentSet = new HashSet<>(sortedMonths);
            hasOlder = false;
        }

        List<String> displayedMonths = new ArrayList<>();
        if (hasOlder) {
            displayedMonths.add(OLDER_KEY);
        }
        for (YearMonth ym : sortedMonths) {
            if (recentSet.contains(ym)) {
                displayedMonths.add(ym.toString());
            }
        }

        Map<Long, LoanMonthlyAccumulator> byLoan = new LinkedHashMap<>();
        for (UnpaidBucket b : buckets) {
            LoanMonthlyAccumulator acc = byLoan.computeIfAbsent(
                b.loanId(),
                id -> new LoanMonthlyAccumulator(b.loanId(), b.loanNumber(), b.borrowerName(), b.penaltyDue()));
            String bucketKey = recentSet.contains(b.ym()) ? b.ym().toString() : OLDER_KEY;
            acc.add(bucketKey, b.unpaid());
        }

        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        for (String m : displayedMonths) {
            totals.put(m, zero);
        }
        BigDecimal penaltyTotal = zero;
        BigDecimal grandTotal = zero;

        List<MonthlyDuesRow> allRows = new ArrayList<>(byLoan.size());
        for (LoanMonthlyAccumulator acc : byLoan.values()) {
            Map<String, BigDecimal> dues = new LinkedHashMap<>();
            BigDecimal rowSum = zero;
            for (String m : displayedMonths) {
                BigDecimal val = Money.scale(acc.dues.getOrDefault(m, zero));
                dues.put(m, val);
                rowSum = rowSum.add(val);
                totals.put(m, Money.scale(totals.get(m).add(val)));
            }
            BigDecimal penalty = includePenalty ? Money.scale(acc.penaltyDue) : null;
            BigDecimal total = Money.scale(includePenalty ? rowSum.add(penalty) : rowSum);
            if (total.compareTo(zero) <= 0) {
                continue;
            }
            if (includePenalty) {
                penaltyTotal = Money.scale(penaltyTotal.add(penalty));
            }
            grandTotal = Money.scale(grandTotal.add(total));
            allRows.add(new MonthlyDuesRow(acc.loanId, acc.loanNumber, acc.borrowerName, dues, penalty, total));
        }

        long totalRows = allRows.size();
        if (pageSpec == null) {
            return new MonthlyDuesSheet(
                displayedMonths, allRows, totals, includePenalty ? penaltyTotal : null, grandTotal,
                0, Math.max(1, allRows.size()), totalRows);
        }
        int start = pageSpec.page() * pageSpec.size();
        List<MonthlyDuesRow> sliced = start >= allRows.size()
            ? List.of()
            : allRows.subList(start, Math.min(allRows.size(), start + pageSpec.size()));
        return new MonthlyDuesSheet(
            displayedMonths, sliced, totals, includePenalty ? penaltyTotal : null, grandTotal,
            pageSpec.page(), pageSpec.size(), totalRows);
    }

    private ExportDocument toExportDocument(LoanType loanType, Long branchId, LocalDate asOf, WorkbookData wb) {
        String branchLabel = branchId == null
            ? "All"
            : branchReadService.nameOf(branchId).orElse("Branch #" + branchId);
        String header = "As of " + asOf.format(HEADER_DATE_FMT) + " \u00b7 Branch: " + branchLabel;

        ExportSheet summarySheet = buildSummarySheet(wb.summary());
        ExportSheet loanDetailsSheet = buildLoanDetailsSheet(wb.loanDetails());
        ExportSheet monthlyDuesSheet = buildMonthlyExportSheet("Monthly Dues", wb.monthlyDues(), false);
        ExportSheet defaultersSheet = buildMonthlyExportSheet("Defaulters Till Date", wb.defaultersTillDate(), true);
        ExportSheet prevMonthsSheet = buildMonthlyExportSheet("Previous Months Defaulters", wb.previousMonths(), true);

        return new ExportDocument(
            ReportCode.DAILY_COLLECTION.title(),
            workspaceLabel(loanType),
            List.of(header),
            true,
            List.of(summarySheet, loanDetailsSheet, monthlyDuesSheet, defaultersSheet, prevMonthsSheet));
    }

    private static ExportSheet buildSummarySheet(DailySummary s) {
        ExportRow footer = new ExportRow(0, Arrays.asList(
            "Total", s.fundsDeployed(), s.totalCollected(), s.outstanding(), s.expectedToday(), s.collectedToday(),
            s.emiPaidToday(), s.penaltyPaidToday(), s.feePaidToday(), s.otherPaidToday(), s.overdue(), s.advance(),
            s.monthExpected(), s.monthCollected(), s.monthShortfall(), formatEfficiency(s.efficiencyPercent())));
        return new ExportSheet(
            "Summary",
            SUMMARY_COLUMNS,
            sink -> {
                for (BranchDailySummary b : s.branches()) {
                    sink.accept(new ExportRow(0, Arrays.asList(
                        b.branchName(), b.fundsDeployed(), b.totalCollected(), b.outstanding(), b.expectedToday(),
                        b.collectedToday(), b.emiPaidToday(), b.penaltyPaidToday(), b.feePaidToday(),
                        b.otherPaidToday(), b.overdue(), b.advance(), b.monthExpected(), b.monthCollected(),
                        b.monthShortfall(), formatEfficiency(b.efficiencyPercent()))));
                }
            },
            footer);
    }

    private static ExportSheet buildLoanDetailsSheet(List<DailyLoanRow> rows) {
        BigDecimal z = Money.scale(BigDecimal.ZERO);
        BigDecimal disbursed = z, todayEmi = z, todayPaid = z, todayEmiPaid = z, todayPenalty = z;
        BigDecimal totalPaid = z, outstanding = z, overdue = z, advance = z;
        BigDecimal dueTill = z, recTill = z, totalPenPaid = z, totalPenDue = z;
        for (DailyLoanRow r : rows) {
            disbursed = disbursed.add(r.disbursed());
            todayEmi = todayEmi.add(r.todayEmi());
            todayPaid = todayPaid.add(r.todayPaid());
            todayEmiPaid = todayEmiPaid.add(r.todayEmiPaid());
            todayPenalty = todayPenalty.add(r.todayPenaltyPaid());
            totalPaid = totalPaid.add(r.totalPaid());
            outstanding = outstanding.add(r.outstanding());
            overdue = overdue.add(r.overdue());
            advance = advance.add(r.advance());
            dueTill = dueTill.add(r.dueTillDate());
            recTill = recTill.add(r.receivedTillDate());
            totalPenPaid = totalPenPaid.add(r.totalPenaltyPaid());
            totalPenDue = totalPenDue.add(r.totalPenaltyDue());
        }
        ExportRow footer = new ExportRow(0, Arrays.asList(
            "Totals", "", "", Money.scale(disbursed), Money.scale(todayEmi), Money.scale(todayPaid),
            Money.scale(todayEmiPaid), Money.scale(todayPenalty), "", Money.scale(totalPaid),
            Money.scale(outstanding), Money.scale(overdue), Money.scale(advance), Money.scale(dueTill),
            Money.scale(recTill), Money.scale(totalPenPaid), Money.scale(totalPenDue), "", null, ""));
        return new ExportSheet(
            "Loan Details",
            LOAN_DETAIL_COLUMNS,
            sink -> {
                for (DailyLoanRow r : rows) {
                    sink.accept(new ExportRow(0, Arrays.asList(
                        r.loanNumber(), r.borrowerName(), r.branchName(), r.disbursed(), r.todayEmi(),
                        r.todayPaid(), r.todayEmiPaid(), r.todayPenaltyPaid(), r.emiOnly() ? "Yes" : "No",
                        r.totalPaid(), r.outstanding(), r.overdue(), r.advance(), r.dueTillDate(),
                        r.receivedTillDate(), r.totalPenaltyPaid(), r.totalPenaltyDue(),
                        r.status().name(), r.lastCollectionDate(), r.migrated() ? "Yes" : "No")));
                }
            },
            footer);
    }

    private static ExportSheet buildMonthlyExportSheet(String sheetName, MonthlyDuesSheet data, boolean includePenalty) {
        List<ExportColumn> cols = new ArrayList<>();
        cols.add(new ExportColumn("Loan No", ColumnKind.TEXT, 14));
        cols.add(new ExportColumn("Borrower", ColumnKind.TEXT, 18));
        for (String m : data.months()) {
            String label = OLDER_KEY.equals(m) ? "Older" : YearMonth.parse(m).format(EXPORT_MONTH_FMT);
            cols.add(new ExportColumn(label, ColumnKind.MONEY, 11));
        }
        if (includePenalty) {
            cols.add(new ExportColumn("Penalty Due", ColumnKind.MONEY, 11));
        }
        cols.add(new ExportColumn("Total", ColumnKind.MONEY, 12));

        List<Object> footerCells = new ArrayList<>();
        footerCells.add("Totals");
        footerCells.add("");
        for (String m : data.months()) {
            footerCells.add(data.totals().getOrDefault(m, Money.scale(BigDecimal.ZERO)));
        }
        if (includePenalty) {
            footerCells.add(data.penaltyDueTotal() != null ? data.penaltyDueTotal() : Money.scale(BigDecimal.ZERO));
        }
        footerCells.add(data.grandTotal());
        ExportRow footer = new ExportRow(0, footerCells);

        return new ExportSheet(
            sheetName,
            cols,
            sink -> {
                for (MonthlyDuesRow row : data.rows()) {
                    List<Object> cells = new ArrayList<>();
                    cells.add(row.loanNumber());
                    cells.add(row.borrowerName());
                    for (String m : data.months()) {
                        cells.add(row.dues().getOrDefault(m, Money.scale(BigDecimal.ZERO)));
                    }
                    if (includePenalty) {
                        cells.add(row.penaltyDue());
                    }
                    cells.add(row.total());
                    sink.accept(new ExportRow(0, cells));
                }
            },
            footer);
    }

    private static DailySummary emptySummary(LocalDate asOf) {
        BigDecimal z = Money.scale(BigDecimal.ZERO);
        return new DailySummary(asOf, z, z, z, z, z, z, z, z, z, z, z, z, z, z, null, List.of());
    }

    private static MonthlyDuesSheet emptyMonthlySheet(PageSpec spec) {
        return new MonthlyDuesSheet(List.of(), List.of(), Map.of(), null, Money.scale(BigDecimal.ZERO),
            spec.page(), spec.size(), 0L);
    }

    private static WorkbookData emptyWorkbook(LocalDate asOf) {
        DailySummary s = emptySummary(asOf);
        MonthlyDuesSheet emptyMonthly = new MonthlyDuesSheet(List.of(), List.of(), Map.of(), null, Money.scale(BigDecimal.ZERO), 0, 20, 0L);
        MonthlyDuesSheet emptyDef = new MonthlyDuesSheet(List.of(), List.of(), Map.of(), Money.scale(BigDecimal.ZERO), Money.scale(BigDecimal.ZERO), 0, 20, 0L);
        return new WorkbookData(s, List.of(), emptyMonthly, emptyDef, emptyDef);
    }

    private static Map<String, Object> logFilters(LocalDate asOf, Long branchId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("asOf", asOf.toString());
        if (branchId != null) {
            m.put("branchId", branchId);
        }
        return m;
    }

    private static String resolveBorrowerName(BorrowerSummary bs) {
        return bs != null && bs.name() != null && !bs.name().isBlank() ? bs.name() : "—";
    }

    private static String formatEfficiency(BigDecimal eff) {
        return eff == null ? "—" : eff.toPlainString() + "%";
    }

    private static String workspaceLabel(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "Business" : "Group";
    }

    public record ScheduledExportResult(ExportDocument document, int rowCount) {
    }

    private enum MonthlyWindow {
        END_OF_MONTH,
        TILL_AS_OF,
        BEFORE_AS_OF_MONTH
    }

    private record WorkbookData(
        DailySummary summary,
        List<DailyLoanRow> loanDetails,
        MonthlyDuesSheet monthlyDues,
        MonthlyDuesSheet defaultersTillDate,
        MonthlyDuesSheet previousMonths
    ) {
        int maxSheetRows() {
            return Math.max(
                summary.branches().size(),
                Math.max(
                    loanDetails.size(),
                    Math.max(
                        monthlyDues.rows().size(),
                        Math.max(defaultersTillDate.rows().size(), previousMonths.rows().size()))));
        }
    }

    private static final class LoanMonthlyAccumulator {
        private final Long loanId;
        private final String loanNumber;
        private final String borrowerName;
        private final BigDecimal penaltyDue;
        private final Map<String, BigDecimal> dues = new HashMap<>();

        private LoanMonthlyAccumulator(Long loanId, String loanNumber, String borrowerName, BigDecimal penaltyDue) {
            this.loanId = loanId;
            this.loanNumber = loanNumber;
            this.borrowerName = borrowerName;
            this.penaltyDue = penaltyDue;
        }

        private void add(String key, BigDecimal amt) {
            dues.merge(key, amt, BigDecimal::add);
        }
    }

    private record BranchMetrics(
        Long branchId,
        BigDecimal fundsDeployed,
        BigDecimal totalCollected,
        BigDecimal outstanding,
        BigDecimal expectedToday,
        BigDecimal collectedToday,
        BigDecimal emiToday,
        BigDecimal penaltyToday,
        BigDecimal feeToday,
        BigDecimal otherToday,
        BigDecimal overdue,
        BigDecimal advance,
        BigDecimal monthExpected,
        BigDecimal monthCollected
    ) {
    }

    private record RawLoanDetail(
        Long loanId,
        String loanNumber,
        Long borrowerId,
        Long branchId,
        BigDecimal disbursed,
        BigDecimal todayEmi,
        BigDecimal todayPaid,
        BigDecimal todayEmiPaid,
        BigDecimal todayPenaltyPaid,
        boolean emiOnly,
        BigDecimal totalPaid,
        BigDecimal outstanding,
        BigDecimal overdue,
        BigDecimal advance,
        BigDecimal dueTillDate,
        BigDecimal receivedTillDate,
        BigDecimal totalPenaltyPaid,
        BigDecimal totalPenaltyDue,
        LoanStatus status,
        LocalDate lastCollectionDate,
        boolean migrated
    ) {
    }

    private record RawUnpaidBucket(
        Long loanId,
        String loanNumber,
        Long borrowerId,
        String ym,
        BigDecimal unpaid,
        BigDecimal penaltyDue
    ) {
    }

    private record UnpaidBucket(
        Long loanId,
        String loanNumber,
        String borrowerName,
        YearMonth ym,
        BigDecimal unpaid,
        BigDecimal penaltyDue
    ) {
    }

    private record RawMonthlyRow(
        Long loanId,
        String loanNumber,
        Long borrowerId,
        LocalDate dueDate,
        BigDecimal unpaid
    ) {
    }

    private record RawMonthlyInstalment(
        Long loanId,
        String loanNumber,
        String borrowerName,
        LocalDate dueDate,
        BigDecimal unpaid,
        BigDecimal penaltyDue
    ) {
    }
}

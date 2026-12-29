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
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.reports.ReportCode;
import com.shreenidhi.microfin.reports.ReportPermissions;
import com.shreenidhi.microfin.reports.api.LoanReportResponse;
import com.shreenidhi.microfin.reports.api.LoanReportResponse.Totals;
import com.shreenidhi.microfin.reports.api.LoanReportRow;
import com.shreenidhi.microfin.reports.export.ColumnKind;
import com.shreenidhi.microfin.reports.export.ExportColumn;
import com.shreenidhi.microfin.reports.export.ExportDocument;
import com.shreenidhi.microfin.reports.export.ExportFormat;
import com.shreenidhi.microfin.reports.export.ExportResponses;
import com.shreenidhi.microfin.reports.export.ExportRow;
import com.shreenidhi.microfin.reports.export.ExportSheet;
import com.shreenidhi.microfin.reports.export.ReportExporter;
import com.shreenidhi.microfin.reports.query.ReportFilterValidator.DateRange;
import com.shreenidhi.microfin.reports.query.ReportFilterValidator.PageSpec;
import com.shreenidhi.microfin.reports.query.ReportScopeSupport.ResolvedScope;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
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
import org.springframework.stereotype.Service;

/** Query and export service for the Loan Report (T-26 rule 6). */
@Service
@RequiredArgsConstructor
public class LoanReportService {

    private static final DateTimeFormatter HEADER_DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final List<ExportColumn> COLUMNS = List.of(
        new ExportColumn("Loan No", ColumnKind.TEXT, 14),
        new ExportColumn("Borrower", ColumnKind.TEXT, 18),
        new ExportColumn("Branch", ColumnKind.TEXT, 14),
        new ExportColumn("Product", ColumnKind.TEXT, 14),
        new ExportColumn("Disbursed On", ColumnKind.DATE, 11),
        new ExportColumn("Disbursed", ColumnKind.MONEY, 12),
        new ExportColumn("Paid", ColumnKind.MONEY, 12),
        new ExportColumn("Outstanding", ColumnKind.MONEY, 12),
        new ExportColumn("Penalty Charged", ColumnKind.MONEY, 12),
        new ExportColumn("Penalty Paid", ColumnKind.MONEY, 12),
        new ExportColumn("Penalty Due", ColumnKind.MONEY, 12),
        new ExportColumn("Overdue", ColumnKind.MONEY, 12),
        new ExportColumn("Advance", ColumnKind.MONEY, 12),
        new ExportColumn("Days Overdue", ColumnKind.INTEGER, 9),
        new ExportColumn("Status", ColumnKind.TEXT, 11),
        new ExportColumn("Migrated", ColumnKind.TEXT, 9)
    );

    private final ReportJdbc reportJdbc;
    private final ReportScopeSupport scopeSupport;
    private final BranchReadService branchReadService;
    private final BorrowerNamePort borrowerNamePort;
    private final ProductCatalog productCatalog;
    private final DownloadLogPort downloadLogPort;
    private final ReportExporter reportExporter;
    private final Clock clock;

    public LoanReportResponse run(
        CurrentUser user,
        LocalDate from,
        LocalDate to,
        Long branchId,
        String rawStatus,
        String rawSearch,
        Integer page,
        Integer size
    ) {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        DateRange range = ReportFilterValidator.validateLoanReportRange(from, to, today);
        LoanStatus status = ReportFilterValidator.parseStatus(rawStatus);
        String q = ReportFilterValidator.normalizeSearch(rawSearch);
        PageSpec pageSpec = ReportFilterValidator.validatePage(page, size);
        ResolvedScope scope = scopeSupport.resolveLoanLevel(user, ReportPermissions.LOAN_VIEW, branchId, range.to());

        QueryPlan plan = preparePlan(scope, range, branchId, status, q);
        LoanReportResponse response;
        if (plan.empty()) {
            response = new LoanReportResponse(List.of(), pageSpec.page(), pageSpec.size(), 0L, zeroTotals());
        } else {
            response = reportJdbc.inSnapshot(() -> {
                TotalsResult summary = countAndTotals(plan);
                List<LoanReportRow> rows = summary.count() == 0
                    ? List.of()
                    : fetchSlice(plan, pageSpec.size(), pageSpec.page() * pageSpec.size());
                return new LoanReportResponse(rows, pageSpec.page(), pageSpec.size(), summary.count(), summary.totals());
            });
        }

        if (pageSpec.page() == 0) {
            downloadLogPort.record(
                ReportCode.LOAN_REPORT.name(),
                scope.loanType(),
                "SCREEN",
                branchId,
                (int) response.totalRows(),
                logFilters(range, branchId, status, q));
        }
        return response;
    }

    public void export(
        CurrentUser user,
        LocalDate from,
        LocalDate to,
        Long branchId,
        String rawStatus,
        String rawSearch,
        String rawFormat,
        HttpServletResponse response
    ) throws IOException {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        DateRange range = ReportFilterValidator.validateLoanReportRange(from, to, today);
        LoanStatus status = ReportFilterValidator.parseStatus(rawStatus);
        String q = ReportFilterValidator.normalizeSearch(rawSearch);
        ExportFormat format = ExportFormat.parse(rawFormat);
        ResolvedScope scope = scopeSupport.resolveLoanLevel(user, ReportPermissions.LOAN_VIEW, branchId, range.to());

        QueryPlan plan = preparePlan(scope, range, branchId, status, q);
        TotalsResult summary = plan.empty()
            ? new TotalsResult(0L, zeroTotals())
            : reportJdbc.inSnapshot(() -> countAndTotals(plan));

        if (summary.count() > ReportJdbc.MAX_EXPORT_ROWS) {
            throw new RuleViolationException(
                "EXPORT_LIMIT_EXCEEDED",
                "Export exceeds maximum of " + ReportJdbc.MAX_EXPORT_ROWS + " rows (" + summary.count() + ")");
        }

        downloadLogPort.record(
            ReportCode.LOAN_REPORT.name(),
            scope.loanType(),
            format.name(),
            branchId,
            (int) summary.count(),
            logFilters(range, branchId, status, q));

        ExportDocument doc = buildDocument(plan, summary);
        ExportResponses.prepare(response, format, ReportCode.LOAN_REPORT.fileSlug());
        reportExporter.write(format, doc, response.getOutputStream());
    }

    public ScheduledExportResult buildScheduledExport(
        LoanType loanType,
        Long branchId,
        LocalDate from,
        LocalDate to
    ) {
        ScopeFilter systemScope = ReportScopeSupport.systemAllScope(SystemUser.ID, branchId);
        ResolvedScope resolved = scopeSupport.resolveForScope(loanType, systemScope, branchId, to);
        QueryPlan plan = preparePlan(resolved, new DateRange(from, to), branchId, null, null);
        TotalsResult summary = plan.empty()
            ? new TotalsResult(0L, zeroTotals())
            : reportJdbc.inSnapshot(() -> countAndTotals(plan));
        if (summary.count() > ReportJdbc.MAX_EXPORT_ROWS) {
            throw new RuleViolationException(
                "EXPORT_LIMIT_EXCEEDED",
                "Export exceeds maximum of " + ReportJdbc.MAX_EXPORT_ROWS + " rows (" + summary.count() + ")");
        }
        return new ScheduledExportResult(buildDocument(plan, summary), (int) summary.count());
    }

    private QueryPlan preparePlan(
        ResolvedScope scope,
        DateRange range,
        Long branchId,
        LoanStatus status,
        String q
    ) {
        Set<Long> matchedBorrowers = q == null
            ? Set.of()
            : borrowerNamePort.matchingIds(scope.loanType(), q);
        boolean empty = scope.empty();
        return new QueryPlan(scope, range, branchId, status, q, matchedBorrowers, empty);
    }

    private ExportDocument buildDocument(QueryPlan plan, TotalsResult summary) {
        String branchLabel = plan.branchId() == null
            ? "All"
            : branchReadService.nameOf(plan.branchId()).orElse("Branch #" + plan.branchId());
        StringBuilder header = new StringBuilder();
        header.append("From ").append(plan.range().from().format(HEADER_DATE_FMT))
            .append(" to ").append(plan.range().to().format(HEADER_DATE_FMT))
            .append(" \u00b7 Branch: ").append(branchLabel);
        if (plan.status() != null) {
            header.append(" \u00b7 Status: ").append(plan.status().name());
        }

        ExportRow footer = new ExportRow(0, Arrays.asList(
            "Totals", "", "", "", null,
            summary.totals().disbursed(),
            summary.totals().paid(),
            summary.totals().outstanding(),
            null, null,
            summary.totals().penaltyDue(),
            summary.totals().overdue(),
            summary.totals().advance(),
            null, "", ""));

        ExportSheet sheet = new ExportSheet(
            "Loan Report",
            COLUMNS,
            sink -> {
                if (plan.empty() || summary.count() == 0) {
                    return;
                }
                reportJdbc.inSnapshot(() -> {
                    int offset = 0;
                    while (offset < summary.count()) {
                        List<LoanReportRow> chunk = fetchSlice(plan, ReportJdbc.CHUNK_SIZE, offset);
                        if (chunk.isEmpty()) {
                            break;
                        }
                        for (LoanReportRow r : chunk) {
                            sink.accept(new ExportRow(0, Arrays.asList(
                                r.loanNumber(),
                                r.borrowerName(),
                                r.branchName(),
                                r.productName(),
                                r.disbursedOn(),
                                r.disbursed(),
                                r.paid(),
                                r.outstanding(),
                                r.penaltyCharged(),
                                r.penaltyPaid(),
                                r.penaltyDue(),
                                r.overdue(),
                                r.advance(),
                                r.daysOverdue(),
                                r.status().name(),
                                r.migrated() ? "Yes" : "No")));
                        }
                        offset += chunk.size();
                    }
                    return null;
                });
            },
            footer);

        return new ExportDocument(
            ReportCode.LOAN_REPORT.title(),
            workspaceLabel(plan.scope().loanType()),
            List.of(header.toString()),
            true,
            List.of(sheet));
    }

    private TotalsResult countAndTotals(QueryPlan plan) {
        Map<String, Object> params = new LinkedHashMap<>();
        String cte = buildCte(plan, params);
        String sql = cte + """
            SELECT COUNT(*) AS total_rows,
                   COALESCE(SUM(disbursed), 0.00) AS sum_disbursed,
                   COALESCE(SUM(paid), 0.00) AS sum_paid,
                   COALESCE(SUM(outstanding), 0.00) AS sum_outstanding,
                   COALESCE(SUM(penalty_due), 0.00) AS sum_penalty_due,
                   COALESCE(SUM(overdue), 0.00) AS sum_overdue,
                   COALESCE(SUM(advance), 0.00) AS sum_advance
              FROM final_loans
            """;
        return reportJdbc.queryForObject(sql, params, (rs, rowNum) -> new TotalsResult(
            rs.getLong("total_rows"),
            new Totals(
                Money.scale(FigureSql.money(rs, "sum_disbursed")),
                Money.scale(FigureSql.money(rs, "sum_paid")),
                Money.scale(FigureSql.money(rs, "sum_outstanding")),
                Money.scale(FigureSql.money(rs, "sum_penalty_due")),
                Money.scale(FigureSql.money(rs, "sum_overdue")),
                Money.scale(FigureSql.money(rs, "sum_advance")))));
    }

    private List<LoanReportRow> fetchSlice(QueryPlan plan, int limit, int offset) {
        Map<String, Object> params = new LinkedHashMap<>();
        String cte = buildCte(plan, params);
        params.put("limitVal", limit);
        params.put("offsetVal", offset);
        String sql = cte + """
            SELECT loan_id, loan_number, borrower_id, branch_id, product_id, disbursed_on,
                   disbursed, paid, outstanding, penalty_charged, penalty_paid, penalty_due,
                   overdue, advance, days_overdue, status_as_of, migrated
              FROM final_loans
             ORDER BY loan_number ASC
             LIMIT :limitVal OFFSET :offsetVal
            """;

        List<RawRow> raw = reportJdbc.query(sql, params, (rs, rowNum) -> new RawRow(
            rs.getLong("loan_id"),
            rs.getString("loan_number"),
            rs.getLong("borrower_id"),
            rs.getLong("branch_id"),
            rs.getLong("product_id"),
            FigureSql.localDate(rs, "disbursed_on"),
            Money.scale(FigureSql.money(rs, "disbursed")),
            Money.scale(FigureSql.money(rs, "paid")),
            Money.scale(FigureSql.money(rs, "outstanding")),
            Money.scale(FigureSql.money(rs, "penalty_charged")),
            Money.scale(FigureSql.money(rs, "penalty_paid")),
            Money.scale(FigureSql.money(rs, "penalty_due")),
            Money.scale(FigureSql.money(rs, "overdue")),
            Money.scale(FigureSql.money(rs, "advance")),
            rs.getInt("days_overdue"),
            LoanStatus.valueOf(rs.getString("status_as_of")),
            rs.getBoolean("migrated")));
        return hydrate(plan.scope().loanType(), raw);
    }

    private String buildCte(QueryPlan plan, Map<String, Object> params) {
        String schema = ReportJdbc.schemaOf(plan.scope().loanType());
        params.put("fromDate", plan.range().from());
        params.put("toDate", plan.range().to());
        StringBuilder where = new StringBuilder("la.disbursed_on <= :toDate");
        where.append(plan.scope().loanPredicate("la", params));
        if (plan.q() != null) {
            params.put("qPattern", "%" + escapeLike(plan.q().toLowerCase(Locale.ROOT)) + "%");
            if (plan.matchedBorrowers().isEmpty()) {
                where.append(" AND LOWER(la.loan_number) LIKE :qPattern ESCAPE '!'");
            } else {
                params.put("qBorrowers", plan.matchedBorrowers());
                where.append(" AND (LOWER(la.loan_number) LIKE :qPattern ESCAPE '!' OR la.borrower_id IN (:qBorrowers))");
            }
        }
        String statusFilter = "";
        if (plan.status() != null) {
            params.put("statusFilter", plan.status().name());
            statusFilter = " WHERE status_as_of = :statusFilter";
        }

        String template = """
            WITH base_loans AS (
                SELECT la.id AS loan_id, la.loan_number, la.borrower_id, la.branch_id, la.product_id,
                       la.disbursed_on, la.principal, la.closed_on, la.migrated_from,
                       (la.closed_on IS NOT NULL AND la.closed_on <= :toDate) AS is_closed,
                       %s AS status_as_of
                  FROM {schema}.loan_account la
                 WHERE %s
            ),
            inst_paid AS (
                SELECT a.installment_id, COALESCE(SUM(a.amount), 0.00) AS paid_to
                  FROM {schema}.loan_allocation a
                  JOIN {schema}.loan_receipt r ON r.id = a.receipt_id
                 WHERE r.receipt_date <= :toDate
                   AND a.kind IN ('PRINCIPAL', 'INTEREST')
                   AND a.installment_id IS NOT NULL
                 GROUP BY a.installment_id
            ),
            inst_by_loan AS (
                SELECT b.loan_id,
                       COALESCE(SUM(i.amount_due), 0.00) AS total_due,
                       COALESCE(SUM(COALESCE(ip.paid_to, 0.00)), 0.00) AS total_paid_to,
                       COALESCE(SUM(CASE WHEN i.due_date <= :toDate THEN GREATEST(0, i.amount_due - COALESCE(ip.paid_to, 0.00)) ELSE 0.00 END), 0.00) AS raw_overdue,
                       COALESCE(SUM(CASE WHEN i.due_date > :toDate THEN COALESCE(ip.paid_to, 0.00) ELSE 0.00 END), 0.00) AS raw_advance,
                       MIN(CASE WHEN i.due_date <= :toDate AND i.amount_due > COALESCE(ip.paid_to, 0.00) THEN i.due_date ELSE NULL END) AS oldest_unpaid
                  FROM base_loans b
                  JOIN {schema}.loan_installment i ON i.loan_id = b.loan_id
                  LEFT JOIN inst_paid ip ON ip.installment_id = i.id
                 GROUP BY b.loan_id
            ),
            receipt_by_loan AS (
                SELECT b.loan_id,
                       COALESCE(SUM(CASE WHEN r.receipt_date BETWEEN :fromDate AND :toDate AND a.kind IN ('PRINCIPAL', 'INTEREST') THEN a.amount ELSE 0.00 END), 0.00) AS paid_range,
                       COALESCE(SUM(CASE WHEN r.receipt_date BETWEEN :fromDate AND :toDate AND a.kind = 'PENALTY' THEN a.amount ELSE 0.00 END), 0.00) AS penalty_paid_range,
                       COALESCE(SUM(CASE WHEN r.receipt_date <= :toDate AND a.kind = 'PENALTY' THEN a.amount ELSE 0.00 END), 0.00) AS penalty_paid_to
                  FROM base_loans b
                  JOIN {schema}.loan_receipt r ON r.loan_id = b.loan_id
                  JOIN {schema}.loan_allocation a ON a.receipt_id = r.id
                 WHERE r.receipt_date <= :toDate
                 GROUP BY b.loan_id
            ),
            charge_by_loan AS (
                SELECT b.loan_id,
                       COALESCE(SUM(CASE WHEN c.charge_type = 'PENALTY' AND c.charged_on BETWEEN :fromDate AND :toDate THEN c.amount ELSE 0.00 END), 0.00) AS penalty_charged_range,
                       COALESCE(SUM(CASE WHEN c.charge_type = 'PENALTY' AND c.charged_on <= :toDate THEN c.amount ELSE 0.00 END), 0.00) AS penalty_charged_to,
                       COALESCE(SUM(CASE WHEN c.charge_type = 'WAIVER' AND c.charged_on <= :toDate AND orig.charge_type = 'PENALTY' THEN -c.amount ELSE 0.00 END), 0.00) AS penalty_waived_to
                  FROM base_loans b
                  JOIN {schema}.loan_charge c ON c.loan_id = b.loan_id
                  LEFT JOIN {schema}.loan_charge orig ON orig.id = c.reverses_charge_id
                 WHERE c.charged_on <= :toDate
                 GROUP BY b.loan_id
            ),
            final_loans AS (
                SELECT b.loan_id, b.loan_number, b.borrower_id, b.branch_id, b.product_id, b.disbursed_on,
                       b.principal AS disbursed,
                       COALESCE(rl.paid_range, 0.00) AS paid,
                       CASE WHEN b.is_closed THEN 0.00 ELSE GREATEST(0, COALESCE(il.total_due, 0.00) - COALESCE(il.total_paid_to, 0.00)) END AS outstanding,
                       COALESCE(cl.penalty_charged_range, 0.00) AS penalty_charged,
                       COALESCE(rl.penalty_paid_range, 0.00) AS penalty_paid,
                       GREATEST(0, COALESCE(cl.penalty_charged_to, 0.00) - COALESCE(cl.penalty_waived_to, 0.00) - COALESCE(rl.penalty_paid_to, 0.00)) AS penalty_due,
                       CASE WHEN b.is_closed THEN 0.00 ELSE COALESCE(il.raw_overdue, 0.00) END AS overdue,
                       CASE WHEN b.is_closed THEN 0.00 ELSE COALESCE(il.raw_advance, 0.00) END AS advance,
                       CASE WHEN b.is_closed OR il.oldest_unpaid IS NULL THEN 0 ELSE DATEDIFF(:toDate, il.oldest_unpaid) END AS days_overdue,
                       b.status_as_of,
                       (b.migrated_from IS NOT NULL) AS migrated
                  FROM base_loans b
                  LEFT JOIN inst_by_loan il ON il.loan_id = b.loan_id
                  LEFT JOIN receipt_by_loan rl ON rl.loan_id = b.loan_id
                  LEFT JOIN charge_by_loan cl ON cl.loan_id = b.loan_id%s
            )
            """.formatted(FigureSql.statusAsOfExpression("la", "toDate"), where, statusFilter);

        return template.replace("{schema}", schema);
    }

    private List<LoanReportRow> hydrate(LoanType loanType, List<RawRow> raw) {
        if (raw.isEmpty()) {
            return List.of();
        }
        Set<Long> borrowerIds = new HashSet<>();
        Set<Long> branchIds = new HashSet<>();
        for (RawRow r : raw) {
            borrowerIds.add(r.borrowerId());
            branchIds.add(r.branchId());
        }
        Map<Long, BorrowerSummary> borrowers = new HashMap<>();
        ReportJdbc.forEachChunk(borrowerIds, chunk -> borrowers.putAll(borrowerNamePort.detailsOf(loanType, chunk)));
        Map<Long, String> branches = branchReadService.namesOf(branchIds);
        Map<Long, String> products = productCatalog.productsFor(loanType).stream()
            .collect(Collectors.toMap(ProductTerms::productId, ProductTerms::name, (a, b) -> a));

        List<LoanReportRow> out = new ArrayList<>(raw.size());
        for (RawRow r : raw) {
            BorrowerSummary bs = borrowers.get(r.borrowerId());
            String borrowerName = bs != null && bs.name() != null && !bs.name().isBlank() ? bs.name() : "—";
            out.add(new LoanReportRow(
                r.loanId(),
                r.loanNumber(),
                borrowerName,
                branches.getOrDefault(r.branchId(), "Branch #" + r.branchId()),
                products.getOrDefault(r.productId(), "Product #" + r.productId()),
                r.disbursedOn(),
                r.disbursed(),
                r.paid(),
                r.outstanding(),
                r.penaltyCharged(),
                r.penaltyPaid(),
                r.penaltyDue(),
                r.overdue(),
                r.advance(),
                r.daysOverdue(),
                r.status(),
                r.migrated()));
        }
        return out;
    }

    private static Totals zeroTotals() {
        BigDecimal z = Money.scale(BigDecimal.ZERO);
        return new Totals(z, z, z, z, z, z);
    }

    private static Map<String, Object> logFilters(DateRange range, Long branchId, LoanStatus status, String q) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("from", range.from().toString());
        m.put("to", range.to().toString());
        if (branchId != null) {
            m.put("branchId", branchId);
        }
        if (status != null) {
            m.put("status", status.name());
        }
        m.put("hasSearch", q != null);
        return m;
    }

    private static String workspaceLabel(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "Business" : "Group";
    }

    private static String escapeLike(String raw) {
        return raw.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    public record ScheduledExportResult(ExportDocument document, int rowCount) {
    }

    private record QueryPlan(
        ResolvedScope scope,
        DateRange range,
        Long branchId,
        LoanStatus status,
        String q,
        Set<Long> matchedBorrowers,
        boolean empty
    ) {
    }

    private record TotalsResult(long count, Totals totals) {
    }

    private record RawRow(
        Long loanId,
        String loanNumber,
        Long borrowerId,
        Long branchId,
        Long productId,
        LocalDate disbursedOn,
        BigDecimal disbursed,
        BigDecimal paid,
        BigDecimal outstanding,
        BigDecimal penaltyCharged,
        BigDecimal penaltyPaid,
        BigDecimal penaltyDue,
        BigDecimal overdue,
        BigDecimal advance,
        int daysOverdue,
        LoanStatus status,
        boolean migrated
    ) {
    }
}

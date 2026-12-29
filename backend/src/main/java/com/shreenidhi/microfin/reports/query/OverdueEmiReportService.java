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
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership.LoanHolder;
import com.shreenidhi.microfin.reports.ReportCode;
import com.shreenidhi.microfin.reports.ReportPermissions;
import com.shreenidhi.microfin.reports.api.OverdueEmiResponse;
import com.shreenidhi.microfin.reports.api.OverdueEmiResponse.Totals;
import com.shreenidhi.microfin.reports.api.OverdueEmiRow;
import com.shreenidhi.microfin.reports.export.ColumnKind;
import com.shreenidhi.microfin.reports.export.ExportColumn;
import com.shreenidhi.microfin.reports.export.ExportDocument;
import com.shreenidhi.microfin.reports.export.ExportFormat;
import com.shreenidhi.microfin.reports.export.ExportResponses;
import com.shreenidhi.microfin.reports.export.ExportRow;
import com.shreenidhi.microfin.reports.export.ExportSheet;
import com.shreenidhi.microfin.reports.export.ReportExporter;
import com.shreenidhi.microfin.reports.query.ReportFilterValidator.OverdueBounds;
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
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Query and export service for the Overdue EMI Report (T-26 rule 8). */
@Service
@RequiredArgsConstructor
public class OverdueEmiReportService {

    private static final DateTimeFormatter HEADER_DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final List<ExportColumn> COLUMNS = List.of(
        new ExportColumn("Loan No", ColumnKind.TEXT, 14),
        new ExportColumn("Borrower", ColumnKind.TEXT, 18),
        new ExportColumn("Mobile", ColumnKind.TEXT, 12),
        new ExportColumn("Branch", ColumnKind.TEXT, 14),
        new ExportColumn("Agent", ColumnKind.TEXT, 14),
        new ExportColumn("Loan Amount", ColumnKind.MONEY, 12),
        new ExportColumn("Paid Till Date", ColumnKind.MONEY, 12),
        new ExportColumn("Paid This Month", ColumnKind.MONEY, 12),
        new ExportColumn("Overdue Inst.", ColumnKind.INTEGER, 9),
        new ExportColumn("Overdue Amount", ColumnKind.MONEY, 12),
        new ExportColumn("Penalty Due", ColumnKind.MONEY, 12),
        new ExportColumn("Total Receivable", ColumnKind.MONEY, 12),
        new ExportColumn("Oldest Due Date", ColumnKind.DATE, 11),
        new ExportColumn("Days Overdue", ColumnKind.INTEGER, 9),
        new ExportColumn("Migrated", ColumnKind.TEXT, 9)
    );

    private final ReportJdbc reportJdbc;
    private final ReportScopeSupport scopeSupport;
    private final BranchReadService branchReadService;
    private final BorrowerNamePort borrowerNamePort;
    private final LoanOwnership loanOwnership;
    private final DownloadLogPort downloadLogPort;
    private final ReportExporter reportExporter;
    private final Clock clock;

    public OverdueEmiResponse run(
        CurrentUser user,
        LocalDate rawAsOf,
        Long branchId,
        Integer minDaysOverdue,
        Integer maxDaysOverdue,
        BigDecimal minOverdueAmount,
        Integer page,
        Integer size
    ) {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        LocalDate asOf = ReportFilterValidator.validateAsOf(rawAsOf, today);
        OverdueBounds bounds = ReportFilterValidator.validateOverdueBounds(
            minDaysOverdue, maxDaysOverdue, minOverdueAmount);
        PageSpec pageSpec = ReportFilterValidator.validatePage(page, size);
        ResolvedScope scope = scopeSupport.resolveLoanLevel(user, ReportPermissions.OVERDUE_EMI_VIEW, branchId, asOf);

        OverdueEmiResponse response;
        if (scope.empty()) {
            response = new OverdueEmiResponse(List.of(), pageSpec.page(), pageSpec.size(), 0L, zeroTotals());
        } else {
            QueryPlan plan = new QueryPlan(scope, asOf, branchId, bounds);
            response = reportJdbc.inSnapshot(() -> {
                Totals totals = countAndTotals(plan);
                List<OverdueEmiRow> rows = totals.loans() == 0
                    ? List.of()
                    : fetchSlice(plan, pageSpec.size(), pageSpec.page() * pageSpec.size());
                return new OverdueEmiResponse(rows, pageSpec.page(), pageSpec.size(), totals.loans(), totals);
            });
        }

        if (pageSpec.page() == 0) {
            downloadLogPort.record(
                ReportCode.OVERDUE_EMI.name(),
                scope.loanType(),
                "SCREEN",
                branchId,
                (int) response.totalRows(),
                logFilters(asOf, branchId, bounds));
        }
        return response;
    }

    public void export(
        CurrentUser user,
        LocalDate rawAsOf,
        Long branchId,
        Integer minDaysOverdue,
        Integer maxDaysOverdue,
        BigDecimal minOverdueAmount,
        String rawFormat,
        HttpServletResponse response
    ) throws IOException {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        LocalDate asOf = ReportFilterValidator.validateAsOf(rawAsOf, today);
        OverdueBounds bounds = ReportFilterValidator.validateOverdueBounds(
            minDaysOverdue, maxDaysOverdue, minOverdueAmount);
        ExportFormat format = ExportFormat.parse(rawFormat);
        ResolvedScope scope = scopeSupport.resolveLoanLevel(user, ReportPermissions.OVERDUE_EMI_VIEW, branchId, asOf);

        QueryPlan plan = new QueryPlan(scope, asOf, branchId, bounds);
        Totals totals = scope.empty() ? zeroTotals() : reportJdbc.inSnapshot(() -> countAndTotals(plan));
        if (totals.loans() > ReportJdbc.MAX_EXPORT_ROWS) {
            throw new RuleViolationException(
                "EXPORT_LIMIT_EXCEEDED",
                "Export exceeds maximum of " + ReportJdbc.MAX_EXPORT_ROWS + " rows (" + totals.loans() + ")");
        }

        downloadLogPort.record(
            ReportCode.OVERDUE_EMI.name(),
            scope.loanType(),
            format.name(),
            branchId,
            (int) totals.loans(),
            logFilters(asOf, branchId, bounds));

        ExportDocument doc = buildDocument(plan, totals);
        ExportResponses.prepare(response, format, ReportCode.OVERDUE_EMI.fileSlug());
        reportExporter.write(format, doc, response.getOutputStream());
    }

    public ScheduledExportResult buildScheduledExport(
        LoanType loanType,
        Long branchId,
        LocalDate asOf,
        Integer minDaysOverdue,
        Integer maxDaysOverdue,
        BigDecimal minOverdueAmount
    ) {
        OverdueBounds bounds = ReportFilterValidator.validateOverdueBounds(
            minDaysOverdue, maxDaysOverdue, minOverdueAmount);
        ScopeFilter systemScope = ReportScopeSupport.systemAllScope(SystemUser.ID, branchId);
        ResolvedScope resolved = scopeSupport.resolveForScope(loanType, systemScope, branchId, asOf);
        QueryPlan plan = new QueryPlan(resolved, asOf, branchId, bounds);
        Totals totals = resolved.empty() ? zeroTotals() : reportJdbc.inSnapshot(() -> countAndTotals(plan));
        if (totals.loans() > ReportJdbc.MAX_EXPORT_ROWS) {
            throw new RuleViolationException(
                "EXPORT_LIMIT_EXCEEDED",
                "Export exceeds maximum of " + ReportJdbc.MAX_EXPORT_ROWS + " rows (" + totals.loans() + ")");
        }
        return new ScheduledExportResult(buildDocument(plan, totals), (int) totals.loans());
    }

    private ExportDocument buildDocument(QueryPlan plan, Totals totals) {
        String branchLabel = plan.branchId() == null
            ? "All"
            : branchReadService.nameOf(plan.branchId()).orElse("Branch #" + plan.branchId());
        String header = "As of " + plan.asOf().format(HEADER_DATE_FMT)
            + " \u00b7 Branch: " + branchLabel
            + " \u00b7 Min Days: " + plan.bounds().minDaysOverdue();

        ExportRow footer = new ExportRow(0, Arrays.asList(
            "Totals (" + totals.loans() + ")", "", "", "", "", null, null, null, null,
            totals.overdueAmount(),
            totals.penaltyDue(),
            totals.totalReceivable(),
            null, null, ""));

        ExportSheet sheet = new ExportSheet(
            "Overdue EMI",
            COLUMNS,
            sink -> {
                if (plan.scope().empty() || totals.loans() == 0) {
                    return;
                }
                reportJdbc.inSnapshot(() -> {
                    int offset = 0;
                    while (offset < totals.loans()) {
                        List<OverdueEmiRow> chunk = fetchSlice(plan, ReportJdbc.CHUNK_SIZE, offset);
                        if (chunk.isEmpty()) {
                            break;
                        }
                        for (OverdueEmiRow r : chunk) {
                            sink.accept(new ExportRow(0, Arrays.asList(
                                r.loanNumber(),
                                r.borrowerName(),
                                r.mobile(),
                                r.branchName(),
                                r.agentName(),
                                r.loanAmount(),
                                r.paidTillDate(),
                                r.paidThisMonth(),
                                r.overdueInstalments(),
                                r.overdueAmount(),
                                r.penaltyDue(),
                                r.totalReceivable(),
                                r.oldestUnpaidDueDate(),
                                r.daysOverdue(),
                                r.migrated() ? "Yes" : "No")));
                        }
                        offset += chunk.size();
                    }
                    return null;
                });
            },
            footer);

        return new ExportDocument(
            ReportCode.OVERDUE_EMI.title(),
            workspaceLabel(plan.scope().loanType()),
            List.of(header),
            true,
            List.of(sheet));
    }

    private Totals countAndTotals(QueryPlan plan) {
        Map<String, Object> params = new LinkedHashMap<>();
        String cte = buildCte(plan, params);
        String sql = cte + """
            SELECT COUNT(*) AS loan_count,
                   COALESCE(SUM(overdue_amount), 0.00) AS sum_overdue,
                   COALESCE(SUM(penalty_due), 0.00) AS sum_penalty,
                   COALESCE(SUM(total_receivable), 0.00) AS sum_receivable
              FROM final_overdue
            """;
        return reportJdbc.queryForObject(sql, params, (rs, rowNum) -> new Totals(
            Money.scale(FigureSql.money(rs, "sum_overdue")),
            Money.scale(FigureSql.money(rs, "sum_penalty")),
            Money.scale(FigureSql.money(rs, "sum_receivable")),
            rs.getLong("loan_count")));
    }

    private List<OverdueEmiRow> fetchSlice(QueryPlan plan, int limit, int offset) {
        Map<String, Object> params = new LinkedHashMap<>();
        String cte = buildCte(plan, params);
        params.put("limitVal", limit);
        params.put("offsetVal", offset);
        String sql = cte + """
            SELECT loan_id, loan_number, borrower_id, branch_id, principal,
                   paid_till_date, paid_this_month, overdue_instalments, overdue_amount,
                   penalty_due, total_receivable, oldest_unpaid_due_date, days_overdue, migrated
              FROM final_overdue
             ORDER BY days_overdue DESC, loan_number ASC
             LIMIT :limitVal OFFSET :offsetVal
            """;
        List<RawRow> raw = reportJdbc.query(sql, params, (rs, rowNum) -> new RawRow(
            rs.getLong("loan_id"),
            rs.getString("loan_number"),
            rs.getLong("borrower_id"),
            rs.getLong("branch_id"),
            Money.scale(FigureSql.money(rs, "principal")),
            Money.scale(FigureSql.money(rs, "paid_till_date")),
            Money.scale(FigureSql.money(rs, "paid_this_month")),
            rs.getInt("overdue_instalments"),
            Money.scale(FigureSql.money(rs, "overdue_amount")),
            Money.scale(FigureSql.money(rs, "penalty_due")),
            Money.scale(FigureSql.money(rs, "total_receivable")),
            FigureSql.localDate(rs, "oldest_unpaid_due_date"),
            rs.getInt("days_overdue"),
            rs.getBoolean("migrated")));
        return hydrate(plan.scope().loanType(), plan.asOf(), raw);
    }

    private String buildCte(QueryPlan plan, Map<String, Object> params) {
        String schema = ReportJdbc.schemaOf(plan.scope().loanType());
        LocalDate asOf = plan.asOf();
        LocalDate monthStart = asOf.withDayOfMonth(1);
        params.put("asOf", asOf);
        params.put("monthStart", monthStart);
        params.put("minDays", plan.bounds().minDaysOverdue());
        StringBuilder extraWhere = new StringBuilder();
        if (plan.bounds().maxDaysOverdue() != null) {
            params.put("maxDays", plan.bounds().maxDaysOverdue());
            extraWhere.append(" AND days_overdue <= :maxDays");
        }
        if (plan.bounds().minOverdueAmount() != null) {
            params.put("minOverdueAmt", plan.bounds().minOverdueAmount());
            extraWhere.append(" AND overdue_amount >= :minOverdueAmt");
        } else {
            extraWhere.append(" AND overdue_amount > 0");
        }

        String loanWhere = "la.disbursed_on <= :asOf AND (la.closed_on IS NULL OR la.closed_on > :asOf)"
            + plan.scope().loanPredicate("la", params);

        String template = """
            WITH base_loans AS (
                SELECT la.id AS loan_id, la.loan_number, la.borrower_id, la.branch_id,
                       la.principal, la.migrated_from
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
            inst_agg AS (
                SELECT b.loan_id,
                       COALESCE(SUM(CASE WHEN i.due_date <= :asOf AND i.amount_due > COALESCE(ip.paid_as_of, 0.00) THEN 1 ELSE 0 END), 0) AS overdue_instalments,
                       COALESCE(SUM(CASE WHEN i.due_date <= :asOf THEN GREATEST(0, i.amount_due - COALESCE(ip.paid_as_of, 0.00)) ELSE 0.00 END), 0.00) AS overdue_amount,
                       MIN(CASE WHEN i.due_date <= :asOf AND i.amount_due > COALESCE(ip.paid_as_of, 0.00) THEN i.due_date ELSE NULL END) AS oldest_unpaid_due_date
                  FROM base_loans b
                  JOIN {schema}.loan_installment i ON i.loan_id = b.loan_id
                  LEFT JOIN inst_paid ip ON ip.installment_id = i.id
                 GROUP BY b.loan_id
            ),
            receipt_agg AS (
                SELECT b.loan_id,
                       COALESCE(SUM(CASE WHEN a.kind IN ('PRINCIPAL', 'INTEREST') THEN a.amount ELSE 0.00 END), 0.00) AS paid_till_date,
                       COALESCE(SUM(CASE WHEN r.receipt_date >= :monthStart AND a.kind IN ('PRINCIPAL', 'INTEREST') THEN a.amount ELSE 0.00 END), 0.00) AS paid_this_month,
                       COALESCE(SUM(CASE WHEN a.kind = 'PENALTY' THEN a.amount ELSE 0.00 END), 0.00) AS penalty_paid
                  FROM base_loans b
                  JOIN {schema}.loan_receipt r ON r.loan_id = b.loan_id
                  JOIN {schema}.loan_allocation a ON a.receipt_id = r.id
                 WHERE r.receipt_date <= :asOf
                 GROUP BY b.loan_id
            ),
            charge_agg AS (
                SELECT b.loan_id,
                       COALESCE(SUM(CASE WHEN c.charge_type = 'PENALTY' THEN c.amount ELSE 0.00 END), 0.00) AS penalty_charged,
                       COALESCE(SUM(CASE WHEN c.charge_type = 'WAIVER' AND orig.charge_type = 'PENALTY' THEN -c.amount ELSE 0.00 END), 0.00) AS penalty_waived
                  FROM base_loans b
                  JOIN {schema}.loan_charge c ON c.loan_id = b.loan_id
                  LEFT JOIN {schema}.loan_charge orig ON orig.id = c.reverses_charge_id
                 WHERE c.charged_on <= :asOf
                 GROUP BY b.loan_id
            ),
            computed AS (
                SELECT b.loan_id, b.loan_number, b.borrower_id, b.branch_id, b.principal,
                       COALESCE(ra.paid_till_date, 0.00) AS paid_till_date,
                       COALESCE(ra.paid_this_month, 0.00) AS paid_this_month,
                       COALESCE(ia.overdue_instalments, 0) AS overdue_instalments,
                       COALESCE(ia.overdue_amount, 0.00) AS overdue_amount,
                       GREATEST(0, COALESCE(ca.penalty_charged, 0.00) - COALESCE(ca.penalty_waived, 0.00) - COALESCE(ra.penalty_paid, 0.00)) AS penalty_due,
                       ia.oldest_unpaid_due_date,
                       CASE WHEN ia.oldest_unpaid_due_date IS NULL THEN 0 ELSE DATEDIFF(:asOf, ia.oldest_unpaid_due_date) END AS days_overdue,
                       (b.migrated_from IS NOT NULL) AS migrated
                  FROM base_loans b
                  LEFT JOIN inst_agg ia ON ia.loan_id = b.loan_id
                  LEFT JOIN receipt_agg ra ON ra.loan_id = b.loan_id
                  LEFT JOIN charge_agg ca ON ca.loan_id = b.loan_id
            ),
            final_overdue AS (
                SELECT loan_id, loan_number, borrower_id, branch_id, principal,
                       paid_till_date, paid_this_month, overdue_instalments, overdue_amount,
                       penalty_due, (overdue_amount + penalty_due) AS total_receivable,
                       oldest_unpaid_due_date, days_overdue, migrated
                  FROM computed
                 WHERE oldest_unpaid_due_date IS NOT NULL
                   AND days_overdue >= :minDays%s
            )
            """.formatted(loanWhere, extraWhere);
        return template.replace("{schema}", schema);
    }

    private List<OverdueEmiRow> hydrate(LoanType loanType, LocalDate asOf, List<RawRow> raw) {
        if (raw.isEmpty()) {
            return List.of();
        }
        Set<Long> borrowerIds = new HashSet<>();
        Set<Long> branchIds = new HashSet<>();
        List<Long> loanIds = new ArrayList<>(raw.size());
        for (RawRow r : raw) {
            borrowerIds.add(r.borrowerId());
            branchIds.add(r.branchId());
            loanIds.add(r.loanId());
        }
        Map<Long, BorrowerSummary> borrowers = new HashMap<>();
        ReportJdbc.forEachChunk(borrowerIds, chunk -> borrowers.putAll(borrowerNamePort.detailsOf(loanType, chunk)));
        Map<Long, String> branches = branchReadService.namesOf(branchIds);
        Map<Long, LoanHolder> holders = new HashMap<>();
        ReportJdbc.forEachChunk(loanIds, chunk -> holders.putAll(loanOwnership.holdersOf(loanType, chunk, asOf)));

        List<OverdueEmiRow> out = new ArrayList<>(raw.size());
        for (RawRow r : raw) {
            BorrowerSummary bs = borrowers.get(r.borrowerId());
            String borrowerName = bs != null && bs.name() != null && !bs.name().isBlank() ? bs.name() : "—";
            String mobile = bs != null && bs.phone() != null && !bs.phone().isBlank() ? bs.phone() : "—";
            LoanHolder holder = holders.get(r.loanId());
            String agentName = holder != null && holder.agentName() != null && !holder.agentName().isBlank()
                ? holder.agentName()
                : "—";
            out.add(new OverdueEmiRow(
                r.loanId(),
                r.loanNumber(),
                borrowerName,
                mobile,
                branches.getOrDefault(r.branchId(), "Branch #" + r.branchId()),
                agentName,
                r.principal(),
                r.paidTillDate(),
                r.paidThisMonth(),
                r.overdueInstalments(),
                r.overdueAmount(),
                r.penaltyDue(),
                r.totalReceivable(),
                r.oldestUnpaidDueDate(),
                r.daysOverdue(),
                r.migrated()));
        }
        return out;
    }

    private static Totals zeroTotals() {
        BigDecimal z = Money.scale(BigDecimal.ZERO);
        return new Totals(z, z, z, 0L);
    }

    private static Map<String, Object> logFilters(LocalDate asOf, Long branchId, OverdueBounds bounds) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("asOf", asOf.toString());
        if (branchId != null) {
            m.put("branchId", branchId);
        }
        m.put("minDaysOverdue", bounds.minDaysOverdue());
        if (bounds.maxDaysOverdue() != null) {
            m.put("maxDaysOverdue", bounds.maxDaysOverdue());
        }
        if (bounds.minOverdueAmount() != null) {
            m.put("minOverdueAmount", bounds.minOverdueAmount());
        }
        return m;
    }

    private static String workspaceLabel(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "Business" : "Group";
    }

    public record ScheduledExportResult(ExportDocument document, int rowCount) {
    }

    private record QueryPlan(
        ResolvedScope scope,
        LocalDate asOf,
        Long branchId,
        OverdueBounds bounds
    ) {
    }

    private record RawRow(
        Long loanId,
        String loanNumber,
        Long borrowerId,
        Long branchId,
        BigDecimal principal,
        BigDecimal paidTillDate,
        BigDecimal paidThisMonth,
        int overdueInstalments,
        BigDecimal overdueAmount,
        BigDecimal penaltyDue,
        BigDecimal totalReceivable,
        LocalDate oldestUnpaidDueDate,
        int daysOverdue,
        boolean migrated
    ) {
    }
}

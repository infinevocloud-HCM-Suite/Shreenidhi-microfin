package com.shreenidhi.microfin.reports.query;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.reports.DownloadLogPort;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership.LoanHolder;
import com.shreenidhi.microfin.reports.ReportCode;
import com.shreenidhi.microfin.reports.ReportPermissions;
import com.shreenidhi.microfin.reports.api.PeriodDueResponse;
import com.shreenidhi.microfin.reports.api.PeriodDueResponse.Totals;
import com.shreenidhi.microfin.reports.api.PeriodDueRow;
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
import com.shreenidhi.microfin.reports.query.ReportFilterValidator.PeriodDueStatus;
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

/** Query and export service for the Period Due List report (T-55, H12). */
@Service
@RequiredArgsConstructor
public class PeriodDueReportService {

    private static final DateTimeFormatter HEADER_DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final List<ExportColumn> COLUMNS = List.of(
        new ExportColumn("Due Date", ColumnKind.DATE, 11),
        new ExportColumn("Loan No", ColumnKind.TEXT, 14),
        new ExportColumn("Seq #", ColumnKind.INTEGER, 7),
        new ExportColumn("Borrower", ColumnKind.TEXT, 18),
        new ExportColumn("Mobile", ColumnKind.TEXT, 12),
        new ExportColumn("Branch", ColumnKind.TEXT, 14),
        new ExportColumn("Agent", ColumnKind.TEXT, 14),
        new ExportColumn("Principal Due", ColumnKind.MONEY, 12),
        new ExportColumn("Interest Due", ColumnKind.MONEY, 12),
        new ExportColumn("Amount Due", ColumnKind.MONEY, 12),
        new ExportColumn("Paid", ColumnKind.MONEY, 12),
        new ExportColumn("Balance Due", ColumnKind.MONEY, 12),
        new ExportColumn("Status", ColumnKind.TEXT, 12),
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

    public PeriodDueResponse run(
        CurrentUser user,
        LocalDate rawFrom,
        LocalDate rawTo,
        Long branchId,
        Long agentId,
        String rawStatus,
        String rawQuery,
        Integer page,
        Integer size
    ) {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        DateRange range = ReportFilterValidator.validatePeriodDueRange(rawFrom, rawTo, today);
        PeriodDueStatus status = ReportFilterValidator.parsePeriodDueStatus(rawStatus);
        String q = ReportFilterValidator.normalizeSearch(rawQuery);
        PageSpec pageSpec = ReportFilterValidator.validatePage(page, size);
        ResolvedScope scope = scopeSupport.resolveLoanLevel(
            user, ReportPermissions.PERIOD_DUE_VIEW, branchId, today);
        checkOwnAgent(scope, agentId);

        // Spec §8 step 7: an empty scope returns before any held-loan or borrower lookup (step 8).
        Set<Long> agentLoanIds = !scope.empty() && agentId != null
            ? loanOwnership.heldLoanIds(scope.loanType(), agentId, today)
            : null;
        Set<Long> borrowerIds = !scope.empty() && q != null
            ? borrowerNamePort.matchingIds(scope.loanType(), q)
            : Set.of();

        PeriodDueResponse response;
        if (scope.empty() || (agentLoanIds != null && agentLoanIds.isEmpty())) {
            response = new PeriodDueResponse(
                range.from(), range.to(), List.of(), pageSpec.page(), pageSpec.size(), 0L, zeroTotals());
        } else {
            QueryPlan plan = new QueryPlan(scope, today, range, branchId, agentId, status, q, agentLoanIds, borrowerIds);
            response = reportJdbc.inSnapshot(() -> {
                Totals totals = countAndTotals(plan);
                List<PeriodDueRow> rows = totals.instalments() == 0
                    ? List.of()
                    : fetchSlice(plan, pageSpec.size(), pageSpec.page() * pageSpec.size());
                return new PeriodDueResponse(
                    range.from(), range.to(), rows, pageSpec.page(), pageSpec.size(), totals.instalments(), totals);
            });
        }

        if (pageSpec.page() == 0) {
            downloadLogPort.record(
                ReportCode.PERIOD_DUE.name(),
                scope.loanType(),
                "SCREEN",
                branchId,
                (int) response.totalRows(),
                logFilters(range, branchId, agentId, status, q));
        }
        return response;
    }

    public void export(
        CurrentUser user,
        LocalDate rawFrom,
        LocalDate rawTo,
        Long branchId,
        Long agentId,
        String rawStatus,
        String rawQuery,
        String rawFormat,
        HttpServletResponse response
    ) throws IOException {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        DateRange range = ReportFilterValidator.validatePeriodDueRange(rawFrom, rawTo, today);
        PeriodDueStatus status = ReportFilterValidator.parsePeriodDueStatus(rawStatus);
        String q = ReportFilterValidator.normalizeSearch(rawQuery);
        ExportFormat format = ExportFormat.parse(rawFormat);
        ResolvedScope scope = scopeSupport.resolveLoanLevel(
            user, ReportPermissions.PERIOD_DUE_VIEW, branchId, today);
        checkOwnAgent(scope, agentId);

        Set<Long> agentLoanIds = !scope.empty() && agentId != null
            ? loanOwnership.heldLoanIds(scope.loanType(), agentId, today)
            : null;
        Set<Long> borrowerIds = !scope.empty() && q != null
            ? borrowerNamePort.matchingIds(scope.loanType(), q)
            : Set.of();

        QueryPlan plan = new QueryPlan(scope, today, range, branchId, agentId, status, q, agentLoanIds, borrowerIds);
        boolean empty = scope.empty() || (agentLoanIds != null && agentLoanIds.isEmpty());
        Totals totals = empty ? zeroTotals() : reportJdbc.inSnapshot(() -> countAndTotals(plan));
        if (totals.instalments() > ReportJdbc.MAX_EXPORT_ROWS) {
            throw new RuleViolationException(
                "EXPORT_LIMIT_EXCEEDED",
                "Export exceeds maximum of " + ReportJdbc.MAX_EXPORT_ROWS + " rows (" + totals.instalments() + ")");
        }

        downloadLogPort.record(
            ReportCode.PERIOD_DUE.name(),
            scope.loanType(),
            format.name(),
            branchId,
            (int) totals.instalments(),
            logFilters(range, branchId, agentId, status, q));

        ExportDocument doc = buildDocument(plan, totals, empty);
        ExportResponses.prepare(response, format, ReportCode.PERIOD_DUE.fileSlug());
        reportExporter.write(format, doc, response.getOutputStream());
    }

    private void checkOwnAgent(ResolvedScope scope, Long agentId) {
        if (scope.scope().isOwn() && agentId != null && !agentId.equals(scope.scope().userId())) {
            throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Access denied for another agent");
        }
    }

    private ExportDocument buildDocument(QueryPlan plan, Totals totals, boolean empty) {
        String branchLabel = plan.branchId() == null
            ? "All"
            : branchReadService.nameOf(plan.branchId()).orElse("Branch #" + plan.branchId());
        String header = "From " + plan.range().from().format(HEADER_DATE_FMT)
            + " to " + plan.range().to().format(HEADER_DATE_FMT)
            + " \u00b7 Branch: " + branchLabel
            + " \u00b7 Status: " + plan.status().name();

        ExportRow footer = new ExportRow(0, Arrays.asList(
            "Totals (" + totals.instalments() + " inst / " + totals.loans() + " loans)",
            "", null, "", "", "", "",
            totals.principalDue(),
            totals.interestDue(),
            totals.amountDue(),
            totals.paidAmount(),
            totals.balanceDue(),
            "", ""));

        ExportSheet sheet = new ExportSheet(
            "Period Due",
            COLUMNS,
            sink -> {
                if (empty || totals.instalments() == 0) {
                    return;
                }
                reportJdbc.inSnapshot(() -> {
                    int offset = 0;
                    while (offset < totals.instalments()) {
                        List<PeriodDueRow> chunk = fetchSlice(plan, ReportJdbc.CHUNK_SIZE, offset);
                        if (chunk.isEmpty()) {
                            break;
                        }
                        for (PeriodDueRow r : chunk) {
                            sink.accept(new ExportRow(0, Arrays.asList(
                                r.dueDate(),
                                r.loanNumber(),
                                r.seqNo(),
                                r.borrowerName(),
                                r.mobile(),
                                r.branchName(),
                                r.agentName(),
                                r.principalDue(),
                                r.interestDue(),
                                r.amountDue(),
                                r.paidAmount(),
                                r.balanceDue(),
                                r.status(),
                                r.migrated() ? "Yes" : "No")));
                        }
                        offset += chunk.size();
                    }
                    return null;
                });
            },
            footer);

        return new ExportDocument(
            ReportCode.PERIOD_DUE.title(),
            workspaceLabel(plan.scope().loanType()),
            List.of(header),
            true,
            List.of(sheet));
    }

    private Totals countAndTotals(QueryPlan plan) {
        Map<String, Object> params = new LinkedHashMap<>();
        String where = buildWhere(plan, params);
        String schema = ReportJdbc.schemaOf(plan.scope().loanType());
        String sql = """
            SELECT COUNT(*) AS inst_count,
                   COUNT(DISTINCT la.id) AS loan_count,
                   COALESCE(SUM(i.principal_due), 0.00) AS sum_principal,
                   COALESCE(SUM(i.interest_due), 0.00) AS sum_interest,
                   COALESCE(SUM(i.amount_due), 0.00) AS sum_amount,
                   COALESCE(SUM(i.paid_amount), 0.00) AS sum_paid,
                   COALESCE(SUM(GREATEST(0, i.amount_due - i.paid_amount)), 0.00) AS sum_balance
              FROM %s.loan_installment i
              JOIN %s.loan_account la ON la.id = i.loan_id
             WHERE %s
            """.formatted(schema, schema, where);
        return reportJdbc.queryForObject(sql, params, (rs, rowNum) -> new Totals(
            rs.getLong("inst_count"),
            rs.getLong("loan_count"),
            Money.scale(FigureSql.money(rs, "sum_principal")),
            Money.scale(FigureSql.money(rs, "sum_interest")),
            Money.scale(FigureSql.money(rs, "sum_amount")),
            Money.scale(FigureSql.money(rs, "sum_paid")),
            Money.scale(FigureSql.money(rs, "sum_balance"))));
    }

    private List<PeriodDueRow> fetchSlice(QueryPlan plan, int limit, int offset) {
        Map<String, Object> params = new LinkedHashMap<>();
        String where = buildWhere(plan, params);
        String schema = ReportJdbc.schemaOf(plan.scope().loanType());
        params.put("limitVal", limit);
        params.put("offsetVal", offset);
        String sql = """
            SELECT i.id AS installment_id,
                   la.id AS loan_id,
                   la.loan_number,
                   i.seq_no,
                   i.due_date,
                   la.borrower_id,
                   la.branch_id,
                   i.principal_due,
                   i.interest_due,
                   i.amount_due,
                   i.paid_amount,
                   GREATEST(0, i.amount_due - i.paid_amount) AS balance_due,
                   (la.migrated_from IS NOT NULL) AS migrated
              FROM %s.loan_installment i
              JOIN %s.loan_account la ON la.id = i.loan_id
             WHERE %s
             ORDER BY i.due_date ASC, la.loan_number ASC, i.seq_no ASC
             LIMIT :limitVal OFFSET :offsetVal
            """.formatted(schema, schema, where);
        List<RawRow> raw = reportJdbc.query(sql, params, (rs, rowNum) -> new RawRow(
            rs.getLong("installment_id"),
            rs.getLong("loan_id"),
            rs.getString("loan_number"),
            rs.getInt("seq_no"),
            FigureSql.localDate(rs, "due_date"),
            rs.getLong("borrower_id"),
            rs.getLong("branch_id"),
            Money.scale(FigureSql.money(rs, "principal_due")),
            Money.scale(FigureSql.money(rs, "interest_due")),
            Money.scale(FigureSql.money(rs, "amount_due")),
            Money.scale(FigureSql.money(rs, "paid_amount")),
            Money.scale(FigureSql.money(rs, "balance_due")),
            rs.getBoolean("migrated")));
        return hydrate(plan.scope().loanType(), plan.today(), raw);
    }

    private String buildWhere(QueryPlan plan, Map<String, Object> params) {
        params.put("fromDate", plan.range().from());
        params.put("toDate", plan.range().to());
        StringBuilder sb = new StringBuilder();
        sb.append("i.due_date BETWEEN :fromDate AND :toDate");
        sb.append(" AND la.status IN ('ACTIVE', 'OVERDUE', 'NPA')");
        sb.append(plan.scope().loanPredicate("la", params));

        if (plan.agentLoanIds() != null) {
            sb.append(" AND la.id IN (:filterAgentLoanIds)");
            params.put("filterAgentLoanIds", plan.agentLoanIds());
        }

        switch (plan.status()) {
            case UNPAID -> sb.append(" AND GREATEST(0, i.amount_due - i.paid_amount) > 0");
            case OVERDUE -> {
                params.put("todayDate", plan.today());
                sb.append(" AND GREATEST(0, i.amount_due - i.paid_amount) > 0 AND i.due_date < :todayDate");
            }
            case PAID -> sb.append(" AND GREATEST(0, i.amount_due - i.paid_amount) = 0");
            case ALL -> {
            }
        }

        if (plan.q() != null) {
            params.put("searchPattern", "%" + plan.q() + "%");
            if (plan.matchingBorrowerIds().isEmpty()) {
                sb.append(" AND LOWER(la.loan_number) LIKE LOWER(:searchPattern)");
            } else {
                params.put("searchBorrowerIds", plan.matchingBorrowerIds());
                sb.append(" AND (LOWER(la.loan_number) LIKE LOWER(:searchPattern)")
                    .append(" OR la.borrower_id IN (:searchBorrowerIds))");
            }
        }
        return sb.toString();
    }

    private List<PeriodDueRow> hydrate(LoanType loanType, LocalDate today, List<RawRow> raw) {
        if (raw.isEmpty()) {
            return List.of();
        }
        Set<Long> borrowerIds = new HashSet<>();
        Set<Long> branchIds = new HashSet<>();
        Set<Long> loanIds = new HashSet<>();
        for (RawRow r : raw) {
            borrowerIds.add(r.borrowerId());
            branchIds.add(r.branchId());
            loanIds.add(r.loanId());
        }
        Map<Long, BorrowerSummary> borrowers = new HashMap<>();
        ReportJdbc.forEachChunk(borrowerIds, chunk -> borrowers.putAll(borrowerNamePort.detailsOf(loanType, chunk)));
        Map<Long, String> branches = branchReadService.namesOf(branchIds);
        Map<Long, LoanHolder> holders = new HashMap<>();
        ReportJdbc.forEachChunk(loanIds, chunk -> holders.putAll(loanOwnership.holdersOf(loanType, chunk, today)));

        List<PeriodDueRow> out = new ArrayList<>(raw.size());
        for (RawRow r : raw) {
            BorrowerSummary bs = borrowers.get(r.borrowerId());
            String borrowerName = bs != null && bs.name() != null && !bs.name().isBlank() ? bs.name() : "—";
            String mobile = bs != null && bs.phone() != null && !bs.phone().isBlank() ? bs.phone() : "—";
            LoanHolder holder = holders.get(r.loanId());
            String agentName = holder != null && holder.agentName() != null && !holder.agentName().isBlank()
                ? holder.agentName()
                : "—";
            String derivedStatus = deriveStatus(r.balanceDue(), r.paidAmount(), r.dueDate(), today);
            out.add(new PeriodDueRow(
                r.installmentId(),
                r.loanId(),
                r.loanNumber(),
                r.seqNo(),
                r.dueDate(),
                borrowerName,
                mobile,
                branches.getOrDefault(r.branchId(), "Branch #" + r.branchId()),
                agentName,
                r.principalDue(),
                r.interestDue(),
                r.amountDue(),
                r.paidAmount(),
                r.balanceDue(),
                derivedStatus,
                r.migrated()));
        }
        return out;
    }

    static String deriveStatus(BigDecimal balanceDue, BigDecimal paidAmount, LocalDate dueDate, LocalDate today) {
        if (balanceDue.compareTo(BigDecimal.ZERO) == 0) {
            return "PAID";
        }
        if (dueDate.isBefore(today)) {
            return "OVERDUE";
        }
        if (paidAmount.compareTo(BigDecimal.ZERO) > 0) {
            return "PARTLY_PAID";
        }
        return "PENDING";
    }

    private static Totals zeroTotals() {
        BigDecimal z = Money.scale(BigDecimal.ZERO);
        return new Totals(0L, 0L, z, z, z, z, z);
    }

    private static Map<String, Object> logFilters(
        DateRange range,
        Long branchId,
        Long agentId,
        PeriodDueStatus status,
        String q
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("from", range.from().toString());
        m.put("to", range.to().toString());
        m.put("status", status.name());
        if (branchId != null) {
            m.put("branchId", branchId);
        }
        if (agentId != null) {
            m.put("agentId", agentId);
        }
        if (q != null) {
            m.put("q", q);
        }
        return m;
    }

    private static String workspaceLabel(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "Business" : "Group";
    }

    private record QueryPlan(
        ResolvedScope scope,
        LocalDate today,
        DateRange range,
        Long branchId,
        Long agentId,
        PeriodDueStatus status,
        String q,
        Set<Long> agentLoanIds,
        Set<Long> matchingBorrowerIds
    ) {
    }

    private record RawRow(
        Long installmentId,
        Long loanId,
        String loanNumber,
        int seqNo,
        LocalDate dueDate,
        Long borrowerId,
        Long branchId,
        BigDecimal principalDue,
        BigDecimal interestDue,
        BigDecimal amountDue,
        BigDecimal paidAmount,
        BigDecimal balanceDue,
        boolean migrated
    ) {
    }
}

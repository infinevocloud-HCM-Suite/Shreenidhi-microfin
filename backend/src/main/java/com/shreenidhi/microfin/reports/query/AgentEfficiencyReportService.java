package com.shreenidhi.microfin.reports.query;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.reports.DownloadLogPort;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership.AgentHeldPeriod;
import com.shreenidhi.microfin.reports.ReportCode;
import com.shreenidhi.microfin.reports.ReportPermissions;
import com.shreenidhi.microfin.reports.api.AgentEfficiencyResponse;
import com.shreenidhi.microfin.reports.api.AgentEfficiencyResponse.DailyPoint;
import com.shreenidhi.microfin.reports.api.AgentEfficiencyResponse.MissedRow;
import com.shreenidhi.microfin.reports.api.AgentEfficiencyResponse.ReceiptRow;
import com.shreenidhi.microfin.reports.api.AgentEfficiencyRow;
import com.shreenidhi.microfin.reports.export.ColumnKind;
import com.shreenidhi.microfin.reports.export.ExportColumn;
import com.shreenidhi.microfin.reports.export.ExportDocument;
import com.shreenidhi.microfin.reports.export.ExportFormat;
import com.shreenidhi.microfin.reports.export.ExportResponses;
import com.shreenidhi.microfin.reports.export.ExportRow;
import com.shreenidhi.microfin.reports.export.ExportSheet;
import com.shreenidhi.microfin.reports.export.ReportExporter;
import com.shreenidhi.microfin.reports.query.ReportFilterValidator.DateRange;
import com.shreenidhi.microfin.reports.query.ReportScopeSupport.ResolvedAgentScope;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Query and 4-sheet export service for Agent Efficiency (T-26 rule 9; decision K2 holder-on-the-day). */
@Service
@RequiredArgsConstructor
public class AgentEfficiencyReportService {

    private static final String UNASSIGNED_LABEL = "Unassigned";
    private static final DateTimeFormatter HEADER_DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private static final List<ExportColumn> AGENT_COLUMNS = List.of(
        new ExportColumn("Agent", ColumnKind.TEXT, 18),
        new ExportColumn("Loans", ColumnKind.INTEGER, 7),
        new ExportColumn("Expected", ColumnKind.MONEY, 12),
        new ExportColumn("Collected", ColumnKind.MONEY, 12),
        new ExportColumn("Efficiency %", ColumnKind.TEXT, 10),
        new ExportColumn("Advance", ColumnKind.MONEY, 11),
        new ExportColumn("Penalty Collected", ColumnKind.MONEY, 12),
        new ExportColumn("Missed Count", ColumnKind.INTEGER, 9),
        new ExportColumn("Missed Amount", ColumnKind.MONEY, 12),
        new ExportColumn("Overdue", ColumnKind.MONEY, 12),
        new ExportColumn("Collected for Others", ColumnKind.MONEY, 13)
    );

    private static final List<ExportColumn> DAY_COLUMNS = List.of(
        new ExportColumn("Date", ColumnKind.DATE, 11),
        new ExportColumn("Agent", ColumnKind.TEXT, 18),
        new ExportColumn("Expected", ColumnKind.MONEY, 12),
        new ExportColumn("Collected", ColumnKind.MONEY, 12)
    );

    private static final List<ExportColumn> MISSED_COLUMNS = List.of(
        new ExportColumn("Loan No", ColumnKind.TEXT, 14),
        new ExportColumn("Borrower", ColumnKind.TEXT, 18),
        new ExportColumn("Agent", ColumnKind.TEXT, 18),
        new ExportColumn("Due Date", ColumnKind.DATE, 11),
        new ExportColumn("Missed Amount", ColumnKind.MONEY, 12)
    );

    private static final List<ExportColumn> RECEIPT_COLUMNS = List.of(
        new ExportColumn("Date", ColumnKind.DATE, 11),
        new ExportColumn("Receipt No", ColumnKind.TEXT, 16),
        new ExportColumn("Loan No", ColumnKind.TEXT, 14),
        new ExportColumn("Credited Agent", ColumnKind.TEXT, 18),
        new ExportColumn("Collected By", ColumnKind.TEXT, 18),
        new ExportColumn("EMI Part", ColumnKind.MONEY, 12),
        new ExportColumn("Penalty Part", ColumnKind.MONEY, 12)
    );

    private final ReportJdbc reportJdbc;
    private final ReportScopeSupport scopeSupport;
    private final LoanOwnership loanOwnership;
    private final BorrowerNamePort borrowerNamePort;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final DownloadLogPort downloadLogPort;
    private final ReportExporter reportExporter;
    private final Clock clock;

    public AgentEfficiencyResponse run(
        CurrentUser user,
        LocalDate from,
        LocalDate to,
        Long branchId,
        Long agentId
    ) {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        DateRange range = ReportFilterValidator.validateEfficiencyRange(from, to, today);
        ResolvedAgentScope scope = scopeSupport.resolveAgentEfficiency(
            user, ReportPermissions.AGENT_EFFICIENCY_VIEW, branchId, agentId);

        AgentEfficiencyResponse response = scope.empty()
            ? emptyResponse(range)
            : computeEfficiency(scope, range, today);

        downloadLogPort.record(
            ReportCode.AGENT_EFFICIENCY.name(),
            scope.loanType(),
            "SCREEN",
            branchId,
            response.rows().size(),
            logFilters(range, branchId, scope.agentId()));
        return response;
    }

    public void export(
        CurrentUser user,
        LocalDate from,
        LocalDate to,
        Long branchId,
        Long agentId,
        String rawFormat,
        HttpServletResponse response
    ) throws IOException {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        DateRange range = ReportFilterValidator.validateEfficiencyRange(from, to, today);
        ExportFormat format = ExportFormat.parse(rawFormat);
        ResolvedAgentScope scope = scopeSupport.resolveAgentEfficiency(
            user, ReportPermissions.AGENT_EFFICIENCY_VIEW, branchId, agentId);

        AgentEfficiencyResponse data = scope.empty()
            ? emptyResponse(range)
            : computeEfficiency(scope, range, today);
        int maxRows = maxSheetRows(data);
        if (maxRows > ReportJdbc.MAX_EXPORT_ROWS) {
            throw new RuleViolationException(
                "EXPORT_LIMIT_EXCEEDED",
                "Export exceeds maximum of " + ReportJdbc.MAX_EXPORT_ROWS + " rows (" + maxRows + ")");
        }

        downloadLogPort.record(
            ReportCode.AGENT_EFFICIENCY.name(),
            scope.loanType(),
            format.name(),
            branchId,
            data.rows().size(),
            logFilters(range, branchId, scope.agentId()));

        ExportDocument doc = buildDocument(scope.loanType(), branchId, data);
        ExportResponses.prepare(response, format, ReportCode.AGENT_EFFICIENCY.fileSlug());
        reportExporter.write(format, doc, response.getOutputStream());
    }

    public ScheduledExportResult buildScheduledExport(
        LoanType loanType,
        Long branchId,
        LocalDate from,
        LocalDate to
    ) {
        LocalDate today = AppTime.today(clock);
        ScopeFilter sysScope = ReportScopeSupport.systemAllScope(SystemUser.ID, branchId);
        ResolvedAgentScope resolved = new ResolvedAgentScope(
            loanType, sysScope, branchId != null ? Set.of(branchId) : Set.of(), null, false);
        AgentEfficiencyResponse data = computeEfficiency(resolved, new DateRange(from, to), today);
        int maxRows = maxSheetRows(data);
        if (maxRows > ReportJdbc.MAX_EXPORT_ROWS) {
            throw new RuleViolationException(
                "EXPORT_LIMIT_EXCEEDED",
                "Export exceeds maximum of " + ReportJdbc.MAX_EXPORT_ROWS + " rows (" + maxRows + ")");
        }
        return new ScheduledExportResult(buildDocument(loanType, branchId, data), data.rows().size());
    }

    private AgentEfficiencyResponse computeEfficiency(
        ResolvedAgentScope scope,
        DateRange range,
        LocalDate today
    ) {
        SnapshotFacts facts = reportJdbc.inSnapshot(() -> fetchSnapshotFacts(scope, range));
        if (facts.loans().isEmpty()) {
            return emptyResponse(range);
        }

        List<Long> allLoanIds = new ArrayList<>(facts.loans().size());
        Set<Long> borrowerIds = new HashSet<>();
        for (LoanSnapshot l : facts.loans()) {
            allLoanIds.add(l.loanId());
            borrowerIds.add(l.borrowerId());
        }

        List<AgentHeldPeriod> heldPeriods = loanOwnership.holdersBetween(
            scope.loanType(), allLoanIds, range.from(), range.to());
        Map<Long, List<AgentHeldPeriod>> holdersByLoan = new HashMap<>();
        Map<Long, String> agentNames = new HashMap<>();
        for (AgentHeldPeriod p : heldPeriods) {
            holdersByLoan.computeIfAbsent(p.loanId(), k -> new ArrayList<>()).add(p);
            if (p.agentUserId() != null && p.agentName() != null) {
                agentNames.putIfAbsent(p.agentUserId(), p.agentName());
            }
        }

        Set<Long> extraStaffIds = new HashSet<>();
        for (ReceiptSnapshot r : facts.receipts()) {
            if (r.collectedBy() != null && !agentNames.containsKey(r.collectedBy())) {
                extraStaffIds.add(r.collectedBy());
            }
        }
        if (scope.agentId() != null && !agentNames.containsKey(scope.agentId())) {
            extraStaffIds.add(scope.agentId());
        }
        if (!extraStaffIds.isEmpty()) {
            agentNames.putAll(staffReadService.displayNames(extraStaffIds));
        }

        Map<Long, BorrowerSummary> borrowers = new HashMap<>();
        ReportJdbc.forEachChunk(borrowerIds, chunk -> borrowers.putAll(borrowerNamePort.detailsOf(scope.loanType(), chunk)));

        Map<Long, AgentAccumulator> accumulators = new LinkedHashMap<>();
        Map<DayAgentKey, DayAccumulator> dayPoints = new LinkedHashMap<>();
        List<MissedRow> missedRows = new ArrayList<>();
        List<ReceiptRow> receiptRows = new ArrayList<>();

        // 1. Open loans held on to + Overdue(to)
        for (LoanSnapshot loan : facts.loans()) {
            if (loan.closedOn() == null || loan.closedOn().isAfter(range.to())) {
                AgentRef holder = resolveHolder(holdersByLoan, agentNames, loan.loanId(), range.to());
                AgentAccumulator acc = bucketFor(accumulators, holder);
                acc.loans += 1;
                acc.overdue = acc.overdue.add(loan.overdueTo());
            }
        }

        // 2. Instalments due in [from, to]
        LocalDate yesterday = today.minusDays(1);
        LocalDate missedCutoff = range.to().isBefore(yesterday) ? range.to() : yesterday;
        for (InstalmentSnapshot inst : facts.instalments()) {
            AgentRef holder = resolveHolder(holdersByLoan, agentNames, inst.loanId(), inst.dueDate());
            AgentAccumulator acc = bucketFor(accumulators, holder);
            acc.expected = acc.expected.add(inst.amountDue());

            DayAgentKey dayKey = new DayAgentKey(inst.dueDate(), holder.userId());
            DayAccumulator dayAcc = dayPoints.computeIfAbsent(
                dayKey, k -> new DayAccumulator(inst.dueDate(), holder));
            dayAcc.expected = dayAcc.expected.add(inst.amountDue());

            if (!inst.dueDate().isAfter(missedCutoff)) {
                BigDecimal missedAmt = inst.amountDue().subtract(inst.paidByDueDate());
                if (missedAmt.compareTo(BigDecimal.ZERO) > 0) {
                    acc.missedCount += 1;
                    acc.missedAmount = acc.missedAmount.add(missedAmt);
                    BorrowerSummary bs = borrowers.get(inst.borrowerId());
                    String borrowerName = bs != null && bs.name() != null && !bs.name().isBlank() ? bs.name() : "—";
                    missedRows.add(new MissedRow(
                        inst.loanNumber(),
                        borrowerName,
                        holder.userId(),
                        holder.name(),
                        inst.dueDate(),
                        Money.scale(missedAmt)));
                }
            }
        }

        // 3. Receipts in [from, to]
        for (ReceiptSnapshot r : facts.receipts()) {
            AgentRef holder = resolveHolder(holdersByLoan, agentNames, r.loanId(), r.receiptDate());
            AgentAccumulator acc = bucketFor(accumulators, holder);
            acc.collected = acc.collected.add(r.emiPart());
            acc.penaltyCollected = acc.penaltyCollected.add(r.penaltyPart());

            DayAgentKey dayKey = new DayAgentKey(r.receiptDate(), holder.userId());
            DayAccumulator dayAcc = dayPoints.computeIfAbsent(
                dayKey, k -> new DayAccumulator(r.receiptDate(), holder));
            dayAcc.collected = dayAcc.collected.add(r.emiPart());

            if (!Objects.equals(holder.userId(), r.collectedBy()) && r.collectedBy() != null) {
                AgentRef collectorRef = new AgentRef(
                    r.collectedBy(),
                    agentNames.getOrDefault(r.collectedBy(), "User #" + r.collectedBy()));
                bucketFor(accumulators, collectorRef).collectedForOthers =
                    bucketFor(accumulators, collectorRef).collectedForOthers.add(r.totalAmount());
            }

            receiptRows.add(new ReceiptRow(
                r.receiptDate(),
                r.receiptNumber(),
                r.loanNumber(),
                holder.userId(),
                holder.name(),
                r.collectedBy(),
                r.collectedBy() == null ? UNASSIGNED_LABEL : agentNames.getOrDefault(r.collectedBy(), "User #" + r.collectedBy()),
                r.emiPart(),
                r.penaltyPart()));
        }

        if (scope.agentId() != null) {
            AgentRef selfRef = new AgentRef(
                scope.agentId(),
                agentNames.getOrDefault(scope.agentId(), "User #" + scope.agentId()));
            accumulators.putIfAbsent(scope.agentId(), new AgentAccumulator(selfRef));
        }

        Long filterAgent = scope.agentId();
        boolean filteringByAgent = scope.scope().isOwn() || filterAgent != null;

        List<AgentEfficiencyRow> rows = new ArrayList<>();
        for (AgentAccumulator acc : accumulators.values()) {
            if (filteringByAgent && !Objects.equals(acc.agent.userId(), filterAgent)) {
                continue;
            }
            rows.add(acc.toRow());
        }
        rows.sort(Comparator.comparing(
            (AgentEfficiencyRow r) -> r.agentUserId() == null ? 1 : 0)
            .thenComparing(AgentEfficiencyRow::agentName));

        List<DailyPoint> filteredDays = dayPoints.values().stream()
            .filter(d -> !filteringByAgent || Objects.equals(d.agent.userId(), filterAgent))
            .map(DayAccumulator::toDto)
            .sorted(Comparator.comparing(DailyPoint::date).thenComparing(DailyPoint::agentName))
            .toList();

        List<MissedRow> filteredMissed = missedRows.stream()
            .filter(m -> !filteringByAgent || Objects.equals(m.agentUserId(), filterAgent))
            .toList();

        List<ReceiptRow> filteredReceipts = receiptRows.stream()
            .filter(r -> !filteringByAgent || Objects.equals(r.creditedAgentUserId(), filterAgent))
            .toList();

        AgentEfficiencyRow total = sumRows(rows);
        return new AgentEfficiencyResponse(
            range.from(),
            range.to(),
            rows,
            total,
            filteredDays,
            filteredMissed,
            filteredReceipts);
    }

    private SnapshotFacts fetchSnapshotFacts(ResolvedAgentScope scope, DateRange range) {
        String schema = ReportJdbc.schemaOf(scope.loanType());
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("fromDate", range.from());
        params.put("toDate", range.to());
        String branchWhere = scope.loanBranchPredicate("la", params);

        String loansSql = """
            WITH base_loans AS (
                SELECT la.id AS loan_id, la.loan_number, la.borrower_id, la.closed_on,
                       (la.closed_on IS NOT NULL AND la.closed_on <= :toDate) AS is_closed
                  FROM {schema}.loan_account la
                 WHERE la.disbursed_on <= :toDate%s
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
            loan_overdue AS (
                SELECT b.loan_id,
                       COALESCE(SUM(CASE WHEN i.due_date <= :toDate THEN GREATEST(0, i.amount_due - COALESCE(ip.paid_to, 0.00)) ELSE 0.00 END), 0.00) AS raw_overdue
                  FROM base_loans b
                  JOIN {schema}.loan_installment i ON i.loan_id = b.loan_id
                  LEFT JOIN inst_paid ip ON ip.installment_id = i.id
                 GROUP BY b.loan_id
            )
            SELECT b.loan_id, b.loan_number, b.borrower_id, b.closed_on,
                   CASE WHEN b.is_closed THEN 0.00 ELSE COALESCE(lo.raw_overdue, 0.00) END AS overdue_to
              FROM base_loans b
              LEFT JOIN loan_overdue lo ON lo.loan_id = b.loan_id
             ORDER BY b.loan_number ASC
            """.formatted(branchWhere).replace("{schema}", schema);

        List<LoanSnapshot> loans = reportJdbc.query(loansSql, params, (rs, rowNum) -> new LoanSnapshot(
            rs.getLong("loan_id"),
            rs.getString("loan_number"),
            rs.getLong("borrower_id"),
            FigureSql.localDate(rs, "closed_on"),
            Money.scale(FigureSql.money(rs, "overdue_to"))));

        if (loans.isEmpty()) {
            return new SnapshotFacts(List.of(), List.of(), List.of());
        }

        String instalmentsSql = """
            SELECT la.id AS loan_id, la.loan_number, la.borrower_id, i.due_date, i.amount_due,
                   COALESCE(SUM(CASE WHEN r.receipt_date <= i.due_date AND a.kind IN ('PRINCIPAL', 'INTEREST') THEN a.amount ELSE 0.00 END), 0.00) AS paid_by_due_date
              FROM {schema}.loan_account la
              JOIN {schema}.loan_installment i ON i.loan_id = la.id
              LEFT JOIN {schema}.loan_allocation a ON a.installment_id = i.id AND a.kind IN ('PRINCIPAL', 'INTEREST')
              LEFT JOIN {schema}.loan_receipt r ON r.id = a.receipt_id AND r.receipt_date <= i.due_date
             WHERE la.disbursed_on <= :toDate%s
               AND i.due_date BETWEEN :fromDate AND :toDate
             GROUP BY la.id, la.loan_number, la.borrower_id, i.id, i.due_date, i.amount_due
             ORDER BY i.due_date ASC, la.loan_number ASC
            """.formatted(branchWhere).replace("{schema}", schema);

        List<InstalmentSnapshot> instalments = reportJdbc.query(instalmentsSql, params, (rs, rowNum) -> new InstalmentSnapshot(
            rs.getLong("loan_id"),
            rs.getString("loan_number"),
            rs.getLong("borrower_id"),
            FigureSql.localDate(rs, "due_date"),
            Money.scale(FigureSql.money(rs, "amount_due")),
            Money.scale(FigureSql.money(rs, "paid_by_due_date"))));

        String receiptsSql = """
            SELECT la.id AS loan_id, la.loan_number, r.receipt_date, r.receipt_number, r.collected_by,
                   r.amount AS total_amount,
                   COALESCE(SUM(CASE WHEN a.kind IN ('PRINCIPAL', 'INTEREST') THEN a.amount ELSE 0.00 END), 0.00) AS emi_part,
                   COALESCE(SUM(CASE WHEN a.kind = 'PENALTY' THEN a.amount ELSE 0.00 END), 0.00) AS penalty_part
              FROM {schema}.loan_account la
              JOIN {schema}.loan_receipt r ON r.loan_id = la.id
              LEFT JOIN {schema}.loan_allocation a ON a.receipt_id = r.id
             WHERE la.disbursed_on <= :toDate%s
               AND r.receipt_date BETWEEN :fromDate AND :toDate
             GROUP BY r.id, la.id, la.loan_number, r.receipt_date, r.receipt_number, r.collected_by, r.amount
             ORDER BY r.receipt_date ASC, r.receipt_number ASC
            """.formatted(branchWhere).replace("{schema}", schema);

        List<ReceiptSnapshot> receipts = reportJdbc.query(receiptsSql, params, (rs, rowNum) -> {
            long cb = rs.getLong("collected_by");
            Long collectedBy = rs.wasNull() ? null : cb;
            return new ReceiptSnapshot(
                rs.getLong("loan_id"),
                rs.getString("loan_number"),
                FigureSql.localDate(rs, "receipt_date"),
                rs.getString("receipt_number"),
                collectedBy,
                Money.scale(FigureSql.money(rs, "total_amount")),
                Money.scale(FigureSql.money(rs, "emi_part")),
                Money.scale(FigureSql.money(rs, "penalty_part")));
        });

        return new SnapshotFacts(loans, instalments, receipts);
    }

    private ExportDocument buildDocument(LoanType loanType, Long branchId, AgentEfficiencyResponse data) {
        String branchLabel = branchId == null
            ? "All"
            : branchReadService.nameOf(branchId).orElse("Branch #" + branchId);
        String header = "From " + data.from().format(HEADER_DATE_FMT)
            + " to " + data.to().format(HEADER_DATE_FMT)
            + " \u00b7 Branch: " + branchLabel;

        AgentEfficiencyRow t = data.total();
        ExportRow agentsFooter = new ExportRow(0, Arrays.asList(
            t.agentName(), t.loans(), t.expected(), t.collected(), formatEfficiency(t.efficiencyPercent()),
            t.advance(), t.penaltyCollected(), t.missedCount(), t.missedAmount(), t.overdue(), t.collectedForOthers()));

        ExportSheet agentsSheet = new ExportSheet(
            "Agents",
            AGENT_COLUMNS,
            sink -> {
                for (AgentEfficiencyRow r : data.rows()) {
                    sink.accept(new ExportRow(0, Arrays.asList(
                        r.agentName(), r.loans(), r.expected(), r.collected(), formatEfficiency(r.efficiencyPercent()),
                        r.advance(), r.penaltyCollected(), r.missedCount(), r.missedAmount(),
                        r.overdue(), r.collectedForOthers())));
                }
            },
            agentsFooter);

        ExportSheet daysSheet = new ExportSheet(
            "Day by day",
            DAY_COLUMNS,
            sink -> {
                for (DailyPoint d : data.days()) {
                    sink.accept(new ExportRow(0, Arrays.asList(
                        d.date(), d.agentName(), d.expected(), d.collected())));
                }
            },
            null);

        ExportSheet missedSheet = new ExportSheet(
            "Missed",
            MISSED_COLUMNS,
            sink -> {
                for (MissedRow m : data.missed()) {
                    sink.accept(new ExportRow(0, Arrays.asList(
                        m.loanNumber(), m.borrowerName(), m.agentName(), m.dueDate(), m.amount())));
                }
            },
            null);

        ExportSheet receiptsSheet = new ExportSheet(
            "Receipts",
            RECEIPT_COLUMNS,
            sink -> {
                for (ReceiptRow r : data.receipts()) {
                    sink.accept(new ExportRow(0, Arrays.asList(
                        r.receiptDate(), r.receiptNumber(), r.loanNumber(), r.creditedAgentName(),
                        r.collectedByName(), r.emiPart(), r.penaltyPart())));
                }
            },
            null);

        return new ExportDocument(
            ReportCode.AGENT_EFFICIENCY.title(),
            workspaceLabel(loanType),
            List.of(header),
            true,
            List.of(agentsSheet, daysSheet, missedSheet, receiptsSheet));
    }

    private static AgentRef resolveHolder(
        Map<Long, List<AgentHeldPeriod>> holdersByLoan,
        Map<Long, String> agentNames,
        Long loanId,
        LocalDate day
    ) {
        List<AgentHeldPeriod> periods = holdersByLoan.get(loanId);
        if (periods != null) {
            for (AgentHeldPeriod p : periods) {
                if (!day.isBefore(p.from()) && !day.isAfter(p.to())) {
                    String name = p.agentName() != null
                        ? p.agentName()
                        : agentNames.getOrDefault(p.agentUserId(), "User #" + p.agentUserId());
                    return new AgentRef(p.agentUserId(), name);
                }
            }
        }
        return new AgentRef(null, UNASSIGNED_LABEL);
    }

    private static AgentAccumulator bucketFor(Map<Long, AgentAccumulator> map, AgentRef ref) {
        return map.computeIfAbsent(ref.userId(), id -> new AgentAccumulator(ref));
    }

    private static AgentEfficiencyRow sumRows(List<AgentEfficiencyRow> rows) {
        BigDecimal z = Money.scale(BigDecimal.ZERO);
        int loans = 0;
        BigDecimal expected = z;
        BigDecimal collected = z;
        BigDecimal advance = z;
        BigDecimal penalty = z;
        int missedCount = 0;
        BigDecimal missedAmount = z;
        BigDecimal overdue = z;
        BigDecimal collectedForOthers = z;
        for (AgentEfficiencyRow r : rows) {
            loans += r.loans();
            expected = expected.add(r.expected());
            collected = collected.add(r.collected());
            advance = advance.add(r.advance());
            penalty = penalty.add(r.penaltyCollected());
            missedCount += r.missedCount();
            missedAmount = missedAmount.add(r.missedAmount());
            overdue = overdue.add(r.overdue());
            collectedForOthers = collectedForOthers.add(r.collectedForOthers());
        }
        return new AgentEfficiencyRow(
            null,
            "Total",
            loans,
            Money.scale(expected),
            Money.scale(collected),
            EfficiencyCalculator.calculate(collected, expected),
            Money.scale(advance),
            Money.scale(penalty),
            missedCount,
            Money.scale(missedAmount),
            Money.scale(overdue),
            Money.scale(collectedForOthers));
    }

    private static AgentEfficiencyResponse emptyResponse(DateRange range) {
        return new AgentEfficiencyResponse(
            range.from(), range.to(), List.of(), sumRows(List.of()), List.of(), List.of(), List.of());
    }

    private static int maxSheetRows(AgentEfficiencyResponse data) {
        return Math.max(
            data.rows().size(),
            Math.max(data.days().size(), Math.max(data.missed().size(), data.receipts().size())));
    }

    private static Map<String, Object> logFilters(DateRange range, Long branchId, Long agentId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("from", range.from().toString());
        m.put("to", range.to().toString());
        if (branchId != null) {
            m.put("branchId", branchId);
        }
        if (agentId != null) {
            m.put("agentId", agentId);
        }
        return m;
    }

    private static String formatEfficiency(BigDecimal eff) {
        return eff == null ? "—" : eff.toPlainString() + "%";
    }

    private static String workspaceLabel(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "Business" : "Group";
    }

    public record ScheduledExportResult(ExportDocument document, int rowCount) {
    }

    private record AgentRef(Long userId, String name) {
    }

    private record DayAgentKey(LocalDate date, Long agentUserId) {
    }

    private static final class AgentAccumulator {
        private final AgentRef agent;
        private int loans = 0;
        private BigDecimal expected = Money.scale(BigDecimal.ZERO);
        private BigDecimal collected = Money.scale(BigDecimal.ZERO);
        private BigDecimal penaltyCollected = Money.scale(BigDecimal.ZERO);
        private int missedCount = 0;
        private BigDecimal missedAmount = Money.scale(BigDecimal.ZERO);
        private BigDecimal overdue = Money.scale(BigDecimal.ZERO);
        private BigDecimal collectedForOthers = Money.scale(BigDecimal.ZERO);

        private AgentAccumulator(AgentRef agent) {
            this.agent = agent;
        }

        private AgentEfficiencyRow toRow() {
            BigDecimal advance = Money.scale(collected.subtract(expected).max(BigDecimal.ZERO));
            return new AgentEfficiencyRow(
                agent.userId(),
                agent.name(),
                loans,
                Money.scale(expected),
                Money.scale(collected),
                EfficiencyCalculator.calculate(collected, expected),
                advance,
                Money.scale(penaltyCollected),
                missedCount,
                Money.scale(missedAmount),
                Money.scale(overdue),
                Money.scale(collectedForOthers));
        }
    }

    private static final class DayAccumulator {
        private final LocalDate date;
        private final AgentRef agent;
        private BigDecimal expected = Money.scale(BigDecimal.ZERO);
        private BigDecimal collected = Money.scale(BigDecimal.ZERO);

        private DayAccumulator(LocalDate date, AgentRef agent) {
            this.date = date;
            this.agent = agent;
        }

        private DailyPoint toDto() {
            return new DailyPoint(date, agent.userId(), agent.name(), Money.scale(expected), Money.scale(collected));
        }
    }

    private record SnapshotFacts(
        List<LoanSnapshot> loans,
        List<InstalmentSnapshot> instalments,
        List<ReceiptSnapshot> receipts
    ) {
    }

    private record LoanSnapshot(
        Long loanId,
        String loanNumber,
        Long borrowerId,
        LocalDate closedOn,
        BigDecimal overdueTo
    ) {
    }

    private record InstalmentSnapshot(
        Long loanId,
        String loanNumber,
        Long borrowerId,
        LocalDate dueDate,
        BigDecimal amountDue,
        BigDecimal paidByDueDate
    ) {
    }

    private record ReceiptSnapshot(
        Long loanId,
        String loanNumber,
        LocalDate receiptDate,
        String receiptNumber,
        Long collectedBy,
        BigDecimal totalAmount,
        BigDecimal emiPart,
        BigDecimal penaltyPart
    ) {
    }
}

package com.shreenidhi.microfin.ledger.accounts;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.reports.DownloadLogPort;
import com.shreenidhi.microfin.common.reports.OnReportDatasource;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.accounts.LoanAccountFilter.Validated;
import com.shreenidhi.microfin.ledger.accounts.LoanAccountsQueryService.QueryPlan;
import com.shreenidhi.microfin.ledger.accounts.api.LoanAccountRow;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.ChargeRow;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.ScheduleAllocation;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.ScheduleRow;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.StatementReceiptItem;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.Summary;
import com.shreenidhi.microfin.ledger.status.api.StatusHistoryRow;
import com.shreenidhi.microfin.reports.export.ColumnKind;
import com.shreenidhi.microfin.reports.export.ExportColumn;
import com.shreenidhi.microfin.reports.export.ExportDocument;
import com.shreenidhi.microfin.reports.export.ExportFormat;
import com.shreenidhi.microfin.reports.export.ExportResponses;
import com.shreenidhi.microfin.reports.export.ExportRow;
import com.shreenidhi.microfin.reports.export.ExportSheet;
import com.shreenidhi.microfin.reports.export.ReportExporter;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Builds {@link ExportDocument} payloads for Loan Accounts list and Loan Statement (T-21 rule 8). */
@Service
@RequiredArgsConstructor
public class LoanAccountExportService {

    static final long MAX_LIST_EXPORT_ROWS = 5_000L;

    private static final List<ExportColumn> LIST_COLUMNS = List.of(
        new ExportColumn("Loan No.", ColumnKind.TEXT, 14),
        new ExportColumn("Borrower", ColumnKind.TEXT, 18),
        new ExportColumn("Branch", ColumnKind.TEXT, 14),
        new ExportColumn("Product", ColumnKind.TEXT, 14),
        new ExportColumn("Agent", ColumnKind.TEXT, 14),
        new ExportColumn("Disbursed", ColumnKind.DATE, 11),
        new ExportColumn("Closed", ColumnKind.DATE, 11),
        new ExportColumn("Status", ColumnKind.TEXT, 11),
        new ExportColumn("DPD", ColumnKind.INTEGER, 6),
        new ExportColumn("Principal", ColumnKind.MONEY, 12),
        new ExportColumn("Overdue", ColumnKind.MONEY, 12),
        new ExportColumn("Penalty Outst.", ColumnKind.MONEY, 12),
        new ExportColumn("Total Outst.", ColumnKind.MONEY, 13),
        new ExportColumn("Total Collected", ColumnKind.MONEY, 13)
    );

    private static final DateTimeFormatter HEADER_DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final LoanAccountsQueryService accountsQueryService;
    private final LoanStatementQueryService statementQueryService;
    private final LoanScopeGuard loanScopeGuard;
    private final BranchReadService branchReadService;
    private final DownloadLogPort downloadLogPort;
    private final ReportExporter reportExporter;

    @OnReportDatasource
    public void exportList(
        CurrentUser user,
        LoanAccountFilter rawFilter,
        String rawFormat,
        HttpServletResponse response
    ) throws IOException {
        Objects.requireNonNull(user, "user must not be null");
        ExportFormat format = ExportFormat.parse(rawFormat);
        QueryPlan plan = accountsQueryService.prepareExportPlan(user, rawFilter);
        if (plan.count() > MAX_LIST_EXPORT_ROWS) {
            throw new RuleViolationException(
                "EXPORT_LIMIT_EXCEEDED",
                "Export exceeds maximum of " + MAX_LIST_EXPORT_ROWS + " rows (" + plan.count() + ")");
        }

        downloadLogPort.record(
            "LOAN_ACCOUNTS",
            plan.loanType(),
            format.name(),
            plan.filter().branchId(),
            (int) plan.count(),
            listLogFilters(plan.filter()));

        String branchName = plan.filter().branchId() == null
            ? "All"
            : branchReadService.nameOf(plan.filter().branchId()).orElse("Branch #" + plan.filter().branchId());

        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        List<Object> footerCells = new ArrayList<>(Arrays.asList(
            "Totals", "", "", "", "", "", "", "", "",
            zero, zero, zero, zero, zero));
        ExportRow footer = new ExportRow(0, footerCells);

        ExportSheet sheet = new ExportSheet(
            "Loan Accounts",
            LIST_COLUMNS,
            sink -> {
                BigDecimal[] totals = {zero, zero, zero, zero, zero};
                accountsQueryService.streamChunks(plan, row -> {
                    totals[0] = totals[0].add(row.principal());
                    totals[1] = totals[1].add(row.overdueAmount());
                    totals[2] = totals[2].add(row.penaltyOutstanding());
                    totals[3] = totals[3].add(row.totalOutstanding());
                    totals[4] = totals[4].add(row.totalCollected());
                    sink.accept(new ExportRow(0, Arrays.asList(
                        str(row.loanNumber()),
                        str(row.borrowerName()),
                        str(row.branchName()),
                        str(row.productName()),
                        str(row.agentName()),
                        row.disbursedOn(),
                        row.closedOn(),
                        row.status().name(),
                        row.dpd(),
                        row.principal(),
                        row.overdueAmount(),
                        row.penaltyOutstanding(),
                        row.totalOutstanding(),
                        row.totalCollected())));
                });
                footerCells.set(9, Money.scale(totals[0]));
                footerCells.set(10, Money.scale(totals[1]));
                footerCells.set(11, Money.scale(totals[2]));
                footerCells.set(12, Money.scale(totals[3]));
                footerCells.set(13, Money.scale(totals[4]));
            },
            footer);

        ExportDocument doc = new ExportDocument(
            "Loan Accounts",
            workspaceLabel(plan.loanType()),
            List.of(listHeaderLine(plan.filter(), branchName)),
            true,
            List.of(sheet));

        ExportResponses.prepare(response, format, "loan-accounts");
        reportExporter.write(format, doc, response.getOutputStream());
    }

    @OnReportDatasource
    public void exportStatement(
        CurrentUser user,
        Long loanId,
        String rawFormat,
        HttpServletResponse response
    ) throws IOException {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = user.loanType();
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        loanScopeGuard.resolveScope(user, LoanAccountPermissions.LOAN_ACCOUNT_VIEW);
        ExportFormat format = ExportFormat.parse(rawFormat);

        LoanStatementResponse statement = statementQueryService.statement(user, loanId);
        Summary s = statement.summary();
        int rowCount = statement.schedule().size() + statement.receipts().size() + statement.charges().size();
        downloadLogPort.record(
            "LOAN_STATEMENT",
            loanType,
            format.name(),
            s.branchId(),
            rowCount,
            Map.of("loanId", loanId));

        ExportDocument doc = new ExportDocument(
            "Loan Statement — " + s.loanNumber(),
            workspaceLabel(loanType),
            List.of("Loan: " + s.loanNumber() + " \u00b7 Branch: " + s.branchName() + " \u00b7 Status: " + s.status().name()),
            false,
            List.of(
                summarySheet(s),
                scheduleSheet(statement),
                receiptsSheet(statement.receipts()),
                chargesSheet(statement.charges()),
                statusHistorySheet(statement.statusHistory())));

        ExportResponses.prepare(response, format, "statement-" + s.loanNumber());
        reportExporter.write(format, doc, response.getOutputStream());
    }

    private static ExportSheet summarySheet(Summary s) {
        List<ExportColumn> cols = List.of(
            new ExportColumn("Field", ColumnKind.TEXT, 28),
            new ExportColumn("Value", ColumnKind.TEXT, 24),
            new ExportColumn("Date", ColumnKind.DATE, 12),
            new ExportColumn("Amount", ColumnKind.MONEY, 16));
        return new ExportSheet("Summary", cols, sink -> {
            addTextKv(sink, "Loan Number", s.loanNumber());
            addTextKv(sink, "Status", s.status().name());
            addTextKv(sink, "Borrower", s.borrowerName() != null ? s.borrowerName() : "—");
            addTextKv(sink, "Borrower Number", s.borrowerNumber() != null ? s.borrowerNumber() : "—");
            addTextKv(sink, "Branch", s.branchName());
            addTextKv(sink, "Product", s.productName());
            addTextKv(sink, "Agent", s.agentName() != null ? s.agentName() : "—");
            addDateKv(sink, "Disbursed On", s.disbursedOn());
            addDateKv(sink, "End Date", s.endDate());
            addDateKv(sink, "Closed On", s.closedOn());
            addTextKv(sink, "DPD", Integer.toString(s.dpd()));
            addMoneyKv(sink, "Principal", s.principal());
            addMoneyKv(sink, "Total Interest", s.totalInterest());
            addMoneyKv(sink, "Total Receivable", s.totalReceivable());
            addMoneyKv(sink, "Instalment Paid", s.instalmentPaid());
            addMoneyKv(sink, "Total Collected", s.totalCollected());
            addMoneyKv(sink, "Overdue Amount", s.overdueAmount());
            addMoneyKv(sink, "Not Yet Due Amount", s.notYetDueAmount());
            addMoneyKv(sink, "Due Today Amount", s.dueTodayAmount());
            addMoneyKv(sink, "Instalment Outstanding", s.instalmentOutstanding());
            addMoneyKv(sink, "Penalty Outstanding", s.penaltyOutstanding());
            addMoneyKv(sink, "Bounce Outstanding", s.bounceOutstanding());
            addMoneyKv(sink, "Fee Outstanding", s.feeOutstanding());
            addMoneyKv(sink, "Total Outstanding", s.totalOutstanding());
            addMoneyKv(sink, "Total Rebated", s.totalRebated());
            addMoneyKv(sink, "Total Written Off", s.totalWrittenOff());
        }, null);
    }

    private static ExportSheet scheduleSheet(LoanStatementResponse statement) {
        List<ExportColumn> cols = List.of(
            new ExportColumn("# / Ref", ColumnKind.TEXT, 18),
            new ExportColumn("Date", ColumnKind.DATE, 12),
            new ExportColumn("Type", ColumnKind.TEXT, 16),
            new ExportColumn("Amount Due / Charged", ColumnKind.MONEY, 14),
            new ExportColumn("Paid", ColumnKind.MONEY, 12),
            new ExportColumn("Balance", ColumnKind.MONEY, 12),
            new ExportColumn("Status", ColumnKind.TEXT, 14));
        return new ExportSheet("Schedule", cols, sink -> {
            for (ScheduleRow row : statement.schedule()) {
                sink.accept(new ExportRow(0, Arrays.asList(
                    Integer.toString(row.seqNo()),
                    row.dueDate(),
                    "Instalment",
                    row.amountDue(),
                    row.paidAmount(),
                    row.balance(),
                    row.derivedStatus())));
                for (ScheduleAllocation alloc : row.allocations()) {
                    sink.accept(new ExportRow(1, Arrays.asList(
                        alloc.receiptNumber(),
                        alloc.receiptDate(),
                        alloc.kind().name(),
                        null,
                        alloc.amount(),
                        null,
                        alloc.receiptReversed() ? "REVERSED" : "POSTED")));
                }
                for (ChargeRow ch : row.charges()) {
                    chargeWithAllocations(sink, ch);
                }
            }
            List<ChargeRow> loanLevel = statement.charges().stream()
                .filter(c -> c.installmentId() == null)
                .toList();
            if (!loanLevel.isEmpty()) {
                sink.accept(new ExportRow(0, Arrays.asList(
                    "Loan-level charges & adjustments", null, "", null, null, null, "")));
                for (ChargeRow ch : loanLevel) {
                    chargeWithAllocations(sink, ch);
                }
            }
        }, null);
    }

    /** A charge sub-row followed by the receipts allocated to it (rule 7.2: each charge with its own allocations). */
    private static void chargeWithAllocations(Consumer<ExportRow> sink, ChargeRow ch) {
        sink.accept(new ExportRow(1, Arrays.asList(
            "Charge #" + ch.chargeId(),
            ch.chargedOn(),
            ch.chargeType().name(),
            ch.amount(),
            ch.paidAmount(),
            ch.balance(),
            ch.derivedStatus())));
        for (ScheduleAllocation alloc : ch.allocations()) {
            sink.accept(new ExportRow(1, Arrays.asList(
                "  \u21b3 " + alloc.receiptNumber(),
                alloc.receiptDate(),
                alloc.kind().name(),
                null,
                alloc.amount(),
                null,
                alloc.receiptReversed() ? "REVERSED" : "POSTED")));
        }
    }

    private static ExportSheet receiptsSheet(List<StatementReceiptItem> receipts) {
        List<ExportColumn> cols = List.of(
            new ExportColumn("Receipt No.", ColumnKind.TEXT, 16),
            new ExportColumn("Date", ColumnKind.DATE, 11),
            new ExportColumn("Mode", ColumnKind.TEXT, 12),
            new ExportColumn("Amount", ColumnKind.MONEY, 12),
            new ExportColumn("Status", ColumnKind.TEXT, 11),
            new ExportColumn("Collected By", ColumnKind.TEXT, 16),
            new ExportColumn("Outstanding After (at posting)", ColumnKind.MONEY, 14),
            new ExportColumn("Notes", ColumnKind.TEXT, 22));
        return new ExportSheet("Receipts", cols, sink -> {
            for (StatementReceiptItem item : receipts) {
                var r = item.receipt();
                StringBuilder note = new StringBuilder();
                if (item.settlement() != null) {
                    note.append("Settlement (Rebate ").append(item.settlement().rebateAmount()).append(")");
                }
                if (item.reversesReceiptNumber() != null) {
                    if (!note.isEmpty()) note.append("; ");
                    note.append("Reverses ").append(item.reversesReceiptNumber());
                }
                if (item.reversedByReceiptNumber() != null) {
                    if (!note.isEmpty()) note.append("; ");
                    note.append("Reversed by ").append(item.reversedByReceiptNumber());
                }
                if (item.reversalReason() != null && !item.reversalReason().isBlank()) {
                    if (!note.isEmpty()) note.append("; ");
                    note.append("Reason: ").append(item.reversalReason());
                }
                sink.accept(new ExportRow(0, Arrays.asList(
                    r.receiptNumber(),
                    r.receiptDate(),
                    r.modeLabel(),
                    r.amount(),
                    r.status().name(),
                    r.collectedByName(),
                    item.outstandingAfter(),
                    note.toString())));
            }
        }, null);
    }

    private static ExportSheet chargesSheet(List<ChargeRow> charges) {
        List<ExportColumn> cols = List.of(
            new ExportColumn("Charge Type", ColumnKind.TEXT, 16),
            new ExportColumn("Date", ColumnKind.DATE, 11),
            new ExportColumn("Instalment #", ColumnKind.TEXT, 10),
            new ExportColumn("Amount", ColumnKind.MONEY, 12),
            new ExportColumn("Paid", ColumnKind.MONEY, 12),
            new ExportColumn("Balance", ColumnKind.MONEY, 12),
            new ExportColumn("Status", ColumnKind.TEXT, 12),
            new ExportColumn("Reason", ColumnKind.TEXT, 22));
        return new ExportSheet("Charges", cols, sink -> {
            for (ChargeRow ch : charges) {
                sink.accept(new ExportRow(0, Arrays.asList(
                    ch.chargeType().name(),
                    ch.chargedOn(),
                    ch.installmentSeqNo() != null ? "#" + ch.installmentSeqNo() : "Loan-level",
                    ch.amount(),
                    ch.paidAmount(),
                    ch.balance(),
                    ch.derivedStatus(),
                    str(ch.reason()))));
            }
        }, null);
    }

    private static ExportSheet statusHistorySheet(List<StatusHistoryRow> history) {
        List<ExportColumn> cols = List.of(
            new ExportColumn("Changed At", ColumnKind.DATE, 16),
            new ExportColumn("From", ColumnKind.TEXT, 14),
            new ExportColumn("To", ColumnKind.TEXT, 14),
            new ExportColumn("Changed By", ColumnKind.TEXT, 18),
            new ExportColumn("Reason", ColumnKind.TEXT, 28));
        return new ExportSheet("Status history", cols, sink -> {
            for (StatusHistoryRow h : history) {
                sink.accept(new ExportRow(0, Arrays.asList(
                    h.changedAt(),
                    h.fromStatus() != null ? h.fromStatus().name() : "—",
                    h.toStatus().name(),
                    str(h.changedByName()),
                    str(h.reason()))));
            }
        }, null);
    }

    private static void addTextKv(Consumer<ExportRow> sink, String key, String value) {
        sink.accept(new ExportRow(0, Arrays.asList(key, value != null ? value : "—", null, null)));
    }

    private static void addDateKv(Consumer<ExportRow> sink, String key, LocalDate value) {
        sink.accept(new ExportRow(0, Arrays.asList(key, value == null ? "—" : "", value, null)));
    }

    private static void addMoneyKv(Consumer<ExportRow> sink, String key, BigDecimal value) {
        sink.accept(new ExportRow(0, Arrays.asList(key, "", null, value)));
    }

    private static String workspaceLabel(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "Business" : "Group";
    }

    private static Map<String, Object> listLogFilters(Validated f) {
        Map<String, Object> filters = new LinkedHashMap<>();
        if (f.branchId() != null) {
            filters.put("branchId", f.branchId());
        }
        if (f.statuses() != null && !f.statuses().isEmpty()) {
            filters.put("statuses", f.statuses().stream().map(Enum::name).sorted().toList());
        }
        if (f.productId() != null) {
            filters.put("productId", f.productId());
        }
        if (f.disbursedFrom() != null) {
            filters.put("disbursedFrom", f.disbursedFrom().toString());
        }
        if (f.disbursedTo() != null) {
            filters.put("disbursedTo", f.disbursedTo().toString());
        }
        if (f.closedFrom() != null) {
            filters.put("closedFrom", f.closedFrom().toString());
        }
        if (f.closedTo() != null) {
            filters.put("closedTo", f.closedTo().toString());
        }
        filters.put("hasSearch", f.q() != null && !f.q().isBlank());
        return filters;
    }

    private static String listHeaderLine(Validated f, String branchName) {
        List<String> parts = new ArrayList<>();
        parts.add("Branch: " + branchName);
        if (f.statuses() != null && !f.statuses().isEmpty()) {
            parts.add("Status: " + f.statuses().stream().map(Enum::name).sorted().collect(Collectors.joining(", ")));
        }
        if (f.disbursedFrom() != null || f.disbursedTo() != null) {
            parts.add("Disbursed: " + formatBound(f.disbursedFrom()) + " to " + formatBound(f.disbursedTo()));
        }
        if (f.closedFrom() != null || f.closedTo() != null) {
            parts.add("Closed: " + formatBound(f.closedFrom()) + " to " + formatBound(f.closedTo()));
        }
        return String.join(" \u00b7 ", parts);
    }

    private static String formatBound(LocalDate date) {
        return date == null ? "—" : date.format(HEADER_DATE_FMT);
    }

    private static String str(String s) {
        return s == null ? "" : s;
    }
}

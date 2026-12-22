package com.shreenidhi.microfin.ledger.accounts;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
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
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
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

    private final LoanAccountsQueryService accountsQueryService;
    private final LoanStatementQueryService statementQueryService;
    private final LoanScopeGuard loanScopeGuard;
    private final ReportExporter reportExporter;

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
                    sink.accept(new ExportRow(0, List.of(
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
            true,
            List.of(sheet));

        ExportResponses.prepare(response, format, "loan-accounts");
        reportExporter.write(format, doc, response.getOutputStream());
    }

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

        ExportDocument doc = new ExportDocument(
            "Loan Statement — " + s.loanNumber(),
            workspaceLabel(loanType),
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
            new ExportColumn("Field", ColumnKind.TEXT, 32),
            new ExportColumn("Value", ColumnKind.TEXT, 48));
        return new ExportSheet("Summary", cols, sink -> {
            addKv(sink, "Loan Number", s.loanNumber());
            addKv(sink, "Status", s.status().name());
            addKv(sink, "Borrower", s.borrowerName() != null ? s.borrowerName() : "—");
            addKv(sink, "Borrower Number", s.borrowerNumber() != null ? s.borrowerNumber() : "—");
            addKv(sink, "Branch", s.branchName());
            addKv(sink, "Product", s.productName());
            addKv(sink, "Agent", s.agentName() != null ? s.agentName() : "—");
            addKv(sink, "Disbursed On", s.disbursedOn());
            addKv(sink, "End Date", s.endDate());
            addKv(sink, "Closed On", s.closedOn());
            addKv(sink, "DPD", s.dpd());
            addKv(sink, "Principal", s.principal());
            addKv(sink, "Total Interest", s.totalInterest());
            addKv(sink, "Total Receivable", s.totalReceivable());
            addKv(sink, "Instalment Paid", s.instalmentPaid());
            addKv(sink, "Total Collected", s.totalCollected());
            addKv(sink, "Overdue Amount", s.overdueAmount());
            addKv(sink, "Not Yet Due Amount", s.notYetDueAmount());
            addKv(sink, "Due Today Amount", s.dueTodayAmount());
            addKv(sink, "Instalment Outstanding", s.instalmentOutstanding());
            addKv(sink, "Penalty Outstanding", s.penaltyOutstanding());
            addKv(sink, "Bounce Outstanding", s.bounceOutstanding());
            addKv(sink, "Fee Outstanding", s.feeOutstanding());
            addKv(sink, "Total Outstanding", s.totalOutstanding());
            addKv(sink, "Total Rebated", s.totalRebated());
            addKv(sink, "Total Written Off", s.totalWrittenOff());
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
                sink.accept(new ExportRow(0, List.of(
                    Integer.toString(row.seqNo()),
                    row.dueDate(),
                    "Instalment",
                    row.amountDue(),
                    row.paidAmount(),
                    row.balance(),
                    row.derivedStatus())));
                for (ScheduleAllocation alloc : row.allocations()) {
                    sink.accept(new ExportRow(1, List.of(
                        alloc.receiptNumber(),
                        alloc.receiptDate(),
                        alloc.kind().name(),
                        "",
                        alloc.amount(),
                        "",
                        alloc.receiptReversed() ? "REVERSED" : "POSTED")));
                }
                for (ChargeRow ch : row.charges()) {
                    sink.accept(new ExportRow(1, List.of(
                        "Charge #" + ch.chargeId(),
                        ch.chargedOn(),
                        ch.chargeType().name(),
                        ch.amount(),
                        ch.paidAmount(),
                        ch.balance(),
                        ch.derivedStatus())));
                }
            }
            List<ChargeRow> loanLevel = statement.charges().stream()
                .filter(c -> c.installmentId() == null)
                .toList();
            if (!loanLevel.isEmpty()) {
                sink.accept(new ExportRow(0, List.of(
                    "Loan-level charges & adjustments", "", "", "", "", "", "")));
                for (ChargeRow ch : loanLevel) {
                    sink.accept(new ExportRow(1, List.of(
                        "Charge #" + ch.chargeId(),
                        ch.chargedOn(),
                        ch.chargeType().name(),
                        ch.amount(),
                        ch.paidAmount(),
                        ch.balance(),
                        ch.derivedStatus())));
                }
            }
        }, null);
    }

    private static ExportSheet receiptsSheet(List<StatementReceiptItem> receipts) {
        List<ExportColumn> cols = List.of(
            new ExportColumn("Receipt No.", ColumnKind.TEXT, 16),
            new ExportColumn("Date", ColumnKind.DATE, 11),
            new ExportColumn("Mode", ColumnKind.TEXT, 12),
            new ExportColumn("Amount", ColumnKind.MONEY, 12),
            new ExportColumn("Status", ColumnKind.TEXT, 11),
            new ExportColumn("Collected By", ColumnKind.TEXT, 16),
            new ExportColumn("Outstanding After", ColumnKind.MONEY, 14),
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
                sink.accept(new ExportRow(0, List.of(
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
                sink.accept(new ExportRow(0, List.of(
                    h.changedAt(),
                    h.fromStatus() != null ? h.fromStatus().name() : "—",
                    h.toStatus().name(),
                    str(h.changedByName()),
                    str(h.reason()))));
            }
        }, null);
    }

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private static void addKv(java.util.function.Consumer<ExportRow> sink, String key, Object value) {
        String formatted;
        if (value == null) {
            formatted = "—";
        } else if (value instanceof LocalDate ld) {
            formatted = ld.format(DATE_FMT);
        } else if (value instanceof BigDecimal bd) {
            NumberFormat nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"));
            nf.setMinimumFractionDigits(2);
            nf.setMaximumFractionDigits(2);
            nf.setGroupingUsed(true);
            formatted = nf.format(bd);
        } else {
            formatted = value.toString();
        }
        sink.accept(new ExportRow(0, List.of(key, formatted)));
    }

    private static String workspaceLabel(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "Business" : "Group";
    }

    private static String str(String s) {
        return s == null ? "" : s;
    }
}

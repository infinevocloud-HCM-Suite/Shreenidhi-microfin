package com.shreenidhi.microfin.ledger.accounts.api;

import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.ledger.accounts.LoanAccountExportService;
import com.shreenidhi.microfin.ledger.accounts.LoanAccountFilter;
import com.shreenidhi.microfin.ledger.accounts.LoanAccountPermissions;
import com.shreenidhi.microfin.ledger.accounts.LoanAccountsQueryService;
import com.shreenidhi.microfin.ledger.accounts.LoanStatementQueryService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for Loan Accounts list, filter options, statement, and exports (T-21 §7). */
@RestController
@RequestMapping("/api/loans")
@RequiredArgsConstructor
public class LoanAccountController {

    private final LoanAccountsQueryService accountsQueryService;
    private final LoanStatementQueryService statementQueryService;
    private final LoanAccountExportService exportService;

    @GetMapping
    @PreAuthorize("hasAuthority('" + LoanAccountPermissions.LOAN_ACCOUNT_VIEW + "')")
    public Page<LoanAccountRow> list(
        @RequestParam(required = false) String q,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) List<String> statuses,
        @RequestParam(required = false) Long productId,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate disbursedFrom,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate disbursedTo,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate closedFrom,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate closedTo,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String sort
    ) {
        CurrentUser user = CurrentUsers.require();
        LoanAccountFilter filter = new LoanAccountFilter(
            q, branchId, statuses, productId, disbursedFrom, disbursedTo, closedFrom, closedTo, sort);
        return accountsQueryService.page(user, filter, page, size);
    }

    @GetMapping("/filter-options")
    @PreAuthorize("hasAuthority('" + LoanAccountPermissions.LOAN_ACCOUNT_VIEW + "')")
    public LoanFilterOptionsDto filterOptions() {
        return accountsQueryService.filterOptions(CurrentUsers.require());
    }

    @GetMapping("/export")
    @PreAuthorize("hasAuthority('" + LoanAccountPermissions.LOAN_ACCOUNT_EXPORT + "')"
        + " and hasAuthority('" + LoanAccountPermissions.LOAN_ACCOUNT_VIEW + "')")
    public void exportList(
        @RequestParam(required = false) String format,
        @RequestParam(required = false) String q,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) List<String> statuses,
        @RequestParam(required = false) Long productId,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate disbursedFrom,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate disbursedTo,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate closedFrom,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate closedTo,
        @RequestParam(required = false) String sort,
        HttpServletResponse response
    ) throws IOException {
        CurrentUser user = CurrentUsers.require();
        LoanAccountFilter filter = new LoanAccountFilter(
            q, branchId, statuses, productId, disbursedFrom, disbursedTo, closedFrom, closedTo, sort);
        exportService.exportList(user, filter, format, response);
    }

    @GetMapping("/{loanId}/statement")
    @PreAuthorize("hasAuthority('" + LoanAccountPermissions.LOAN_ACCOUNT_VIEW + "')")
    public LoanStatementResponse statement(@PathVariable Long loanId) {
        return statementQueryService.statement(CurrentUsers.require(), loanId);
    }

    @GetMapping("/{loanId}/statement/export")
    @PreAuthorize("hasAuthority('" + LoanAccountPermissions.LOAN_ACCOUNT_EXPORT + "')"
        + " and hasAuthority('" + LoanAccountPermissions.LOAN_ACCOUNT_VIEW + "')")
    public void exportStatement(
        @PathVariable Long loanId,
        @RequestParam(required = false) String format,
        HttpServletResponse response
    ) throws IOException {
        exportService.exportStatement(CurrentUsers.require(), loanId, format, response);
    }
}

package com.shreenidhi.microfin.ledger.status.api;

import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.ledger.status.LoanStatusPermissions;
import com.shreenidhi.microfin.ledger.status.LoanStatusQueryService;
import com.shreenidhi.microfin.ledger.status.WriteOffService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for loan status, status history, and admin write-off (T-11). */
@RestController
@RequestMapping("/api/loans/{loanId}")
@RequiredArgsConstructor
public class LoanStatusController {

    private final LoanStatusQueryService loanStatusQueryService;
    private final WriteOffService writeOffService;

    @GetMapping("/status")
    @PreAuthorize("hasAuthority('" + LoanStatusPermissions.LOAN_STATUS_VIEW + "')")
    public StatusPanelResponse status(@PathVariable Long loanId) {
        CurrentUser user = CurrentUsers.require();
        return loanStatusQueryService.panel(user.loanType(), loanId, user);
    }

    @GetMapping("/write-off/preview")
    @PreAuthorize("hasAuthority('" + LoanStatusPermissions.LOAN_WRITE_OFF + "')")
    public WriteOffPreview writeOffPreview(@PathVariable Long loanId) {
        CurrentUser user = CurrentUsers.require();
        return writeOffService.preview(user.loanType(), loanId, user);
    }

    @PostMapping("/write-off")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + LoanStatusPermissions.LOAN_WRITE_OFF + "')")
    public WriteOffResponse writeOff(
        @PathVariable Long loanId,
        @RequestBody(required = false) WriteOffRequest request
    ) {
        CurrentUser user = CurrentUsers.require();
        return writeOffService.writeOff(user.loanType(), loanId, request, user);
    }
}

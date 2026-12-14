package com.shreenidhi.microfin.ledger.journal.api;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.journal.LedgerPermissions;
import com.shreenidhi.microfin.ledger.posting.PostingException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** General-ledger trial balance endpoint. */
@RestController
@RequestMapping("/api/ledger")
@RequiredArgsConstructor
public class TrialBalanceController {

    private final JournalService journalService;
    private final Clock clock;

    @GetMapping("/trial-balance")
    @PreAuthorize("hasAuthority('" + LedgerPermissions.TRIAL_BALANCE_VIEW + "')")
    public TrialBalance trialBalance(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
        @RequestParam(required = false) String loanType
    ) {
        CurrentUser user = CurrentUsers.require();
        LocalDate today = AppTime.today(clock);
        LocalDate effectiveDate = asOf != null ? asOf : today;
        if (effectiveDate.isAfter(today)) {
            throw new PostingException("DATE_IN_FUTURE", "asOf date cannot be in the future");
        }

        LoanType resolvedType = resolveLoanType(loanType, user);
        return journalService.trialBalance(resolvedType, effectiveDate);
    }

    private static LoanType resolveLoanType(String raw, CurrentUser user) {
        if (raw == null || raw.isBlank()) {
            if (user.loanType() == null) {
                throw new ForbiddenException("Active workspace is required");
            }
            return user.loanType();
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if ("BOTH".equals(normalized)) {
            return null;
        }
        if ("BUSINESS".equals(normalized)) {
            return LoanType.BUSINESS;
        }
        if ("GROUP".equals(normalized)) {
            return LoanType.GROUP;
        }
        throw new FieldValidationException(List.of(
            new FieldValidationError("loanType", "INVALID", "loanType must be BUSINESS, GROUP, or BOTH")));
    }
}

package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Writes transactionally bound {@code audit_log} rows for status changes and write-offs (T-11 rule 18). */
@Component
@RequiredArgsConstructor
public class LoanStatusAuditListener {

    private final AuditLogService auditLogService;

    @EventListener
    public void onLoanStatusChanged(LoanStatusChanged event) {
        auditLogService.record(new AuditEvent(
            schemaFor(event.loanType()),
            "loan_account",
            event.loanId(),
            AuditAction.STATUS,
            new StatusBefore(event.fromStatus()),
            new StatusAfter(event.toStatus(), event.dpd(), event.reason()),
            event.reason()
        ));
    }

    @EventListener
    public void onLoanWrittenOff(LoanWrittenOff event) {
        auditLogService.record(new AuditEvent(
            schemaFor(event.loanType()),
            "loan_charge",
            event.chargeId(),
            AuditAction.POST,
            null,
            event,
            event.comment()
        ));
    }

    private static String schemaFor(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "sn_business" : "sn_group";
    }

    record StatusBefore(LoanStatus status) {
    }

    record StatusAfter(LoanStatus status, int dpd, String reason) {
    }
}

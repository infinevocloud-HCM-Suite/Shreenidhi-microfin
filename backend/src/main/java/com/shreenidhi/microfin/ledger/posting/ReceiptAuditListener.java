package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Writes the transactionally bound {@code audit_log} row when {@link ReceiptPosted} is published. */
@Component
@RequiredArgsConstructor
public class ReceiptAuditListener {

    private final AuditLogService auditLogService;

    @EventListener
    public void onReceiptPosted(ReceiptPosted event) {
        String schema = event.loanType() == LoanType.BUSINESS ? "sn_business" : "sn_group";
        String reason = event.backdatedDays() > 0
            ? "BACKDATED " + event.backdatedDays() + " days: " + event.backdateReason()
            : null;
        auditLogService.record(new AuditEvent(
            schema,
            "loan_receipt",
            event.receiptId(),
            AuditAction.POST,
            null,
            event,
            reason
        ));
    }
}

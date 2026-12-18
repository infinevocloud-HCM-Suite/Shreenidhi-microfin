package com.shreenidhi.microfin.ledger.reversal;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.ledger.posting.ReceiptReversed;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Writes the transactionally bound {@code audit_log} row when {@link ReceiptReversed} is published (T-38 rule 20). */
@Component
@RequiredArgsConstructor
public class ReversalAuditListener {

    private final AuditLogService auditLogService;

    @EventListener
    public void onReceiptReversed(ReceiptReversed event) {
        String schema = event.loanType() == LoanType.BUSINESS ? "sn_business" : "sn_group";
        boolean isSystemReplay = Objects.equals(event.requestedBy(), SystemUser.ID);
        boolean selfApproved = !isSystemReplay && Objects.equals(event.requestedBy(), event.approvedBy());
        String reason = selfApproved ? "SELF-APPROVED: " + event.reason() : event.reason();
        auditLogService.record(new AuditEvent(
            schema,
            "loan_receipt",
            event.originalReceiptId(),
            AuditAction.REVERSE,
            null,
            event,
            reason
        ));
    }
}

package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Writes transactionally bound {@code audit_log} rows for penalty charges and waivers. */
@Component
@RequiredArgsConstructor
public class PenaltyAuditListener {

    private final AuditLogService auditLogService;

    @EventListener
    public void onPenaltyCharged(PenaltyCharged event) {
        auditLogService.record(new AuditEvent(
            schemaFor(event.loanType()),
            "loan_charge",
            event.chargeId(),
            AuditAction.POST,
            null,
            event,
            null
        ));
    }

    @EventListener
    public void onPenaltyWaived(PenaltyWaived event) {
        auditLogService.record(new AuditEvent(
            schemaFor(event.loanType()),
            "loan_charge",
            event.chargeId(),
            AuditAction.REVERSE,
            null,
            event,
            event.reason()
        ));
    }

    private static String schemaFor(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "sn_business" : "sn_group";
    }
}

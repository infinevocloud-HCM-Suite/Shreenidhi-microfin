package com.shreenidhi.microfin.ledger.foreclosure;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Transactionally bound audit listener for foreclosure lifecycle events (T-12 rule 11, 14, 25). */
@Component
@RequiredArgsConstructor
public class ForeclosureAuditListener {

    private final AuditLogService auditLogService;

    @EventListener
    public void onRequested(ForeclosureRequested event) {
        auditLogService.record(new AuditEvent(
            schemaOf(event.loanType()),
            "foreclosure",
            event.foreclosureId(),
            AuditAction.INSERT,
            null,
            event,
            event.remarks()
        ));
    }

    @EventListener
    public void onApproved(ForeclosureApproved event) {
        String reason = event.rebateOverridden() && event.overrideReason() != null
            ? "Override: " + event.overrideReason()
            : event.decisionNote();
        auditLogService.record(new AuditEvent(
            schemaOf(event.loanType()),
            "foreclosure",
            event.foreclosureId(),
            AuditAction.UPDATE,
            null,
            event,
            reason
        ));
    }

    @EventListener
    public void onRejected(ForeclosureRejected event) {
        auditLogService.record(new AuditEvent(
            schemaOf(event.loanType()),
            "foreclosure",
            event.foreclosureId(),
            AuditAction.UPDATE,
            null,
            event,
            event.decisionNote()
        ));
    }

    @EventListener
    public void onSettled(ForeclosureSettled event) {
        String schema = schemaOf(event.loanType());
        String reason = "Foreclosed: settlement receipt " + event.receiptNumber()
            + ", rebate " + event.rebateAmount();
        auditLogService.record(new AuditEvent(
            schema,
            "foreclosure",
            event.foreclosureId(),
            AuditAction.UPDATE,
            null,
            event,
            reason
        ));
        auditLogService.record(new AuditEvent(
            schema,
            "loan_account",
            event.loanId(),
            AuditAction.FORECLOSE,
            null,
            event,
            reason
        ));
    }

    private static String schemaOf(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "sn_business" : "sn_group";
    }
}

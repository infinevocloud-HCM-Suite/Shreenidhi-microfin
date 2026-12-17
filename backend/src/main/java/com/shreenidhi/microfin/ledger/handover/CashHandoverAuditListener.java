package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Writes transactionally bound {@code audit_log} rows for cash handover declarations and confirmations. */
@Component
@RequiredArgsConstructor
public class CashHandoverAuditListener {

    private final AuditLogService auditLogService;

    @EventListener
    public void onDeclared(CashHandoverDeclared event) {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("declaredAmount", event.previousDeclaredAmount());
        before.put("remarks", event.previousRemarks());

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("declaredAmount", event.declaredAmount());
        after.put("branchId", event.branchId());
        after.put("status", event.status());
        after.put("remarks", event.remarks());

        auditLogService.record(new AuditEvent(
            schemaOf(event.loanType()),
            "cash_handover",
            event.handoverId(),
            AuditAction.UPDATE,
            before,
            after,
            event.remarks()
        ));
    }

    @EventListener
    public void onConfirmed(CashHandoverConfirmed event) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("agentUserId", event.agentUserId());
        after.put("branchId", event.branchId());
        after.put("handoverDate", event.handoverDate());
        after.put("openingBalance", event.openingBalance());
        after.put("cashCollected", event.cashCollected());
        after.put("expected", event.expected());
        after.put("cashHanded", event.cashHanded());
        after.put("shortfall", event.shortfall());
        after.put("status", event.status());
        after.put("journalEntryId", event.journalEntryId());

        auditLogService.record(new AuditEvent(
            schemaOf(event.loanType()),
            "cash_handover",
            event.handoverId(),
            AuditAction.POST,
            null,
            after,
            event.remarks()
        ));
    }

    private static String schemaOf(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "sn_business" : "sn_group";
    }

    // Keep unused import warning clean if needed; BigDecimal is referenced via event accessors.
    @SuppressWarnings("unused")
    private static BigDecimal keep(BigDecimal v) {
        return v;
    }
}

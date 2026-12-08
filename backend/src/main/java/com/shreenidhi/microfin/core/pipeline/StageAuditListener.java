package com.shreenidhi.microfin.core.pipeline;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Writes a {@code STAGE} entry to {@code sn_core.audit_log} inside the stage transaction on {@link StageMoved}. */
@Component
public class StageAuditListener {

    private final AuditLogService auditLogService;
    private final Map<LoanType, StageSubjectPort> ports = new EnumMap<>(LoanType.class);

    public StageAuditListener(
        AuditLogService auditLogService,
        List<StageSubjectPort> portBeans
    ) {
        this.auditLogService = auditLogService;
        for (StageSubjectPort port : portBeans) {
            StageSubjectPort prev = this.ports.put(port.loanType(), port);
            if (prev != null) {
                throw new IllegalStateException("Duplicate StageSubjectPort for loanType " + port.loanType());
            }
        }
    }

    @EventListener
    public void onStageMoved(StageMoved event) {
        StageSubjectPort port = ports.get(event.loanType());
        if (port == null) {
            throw new IllegalStateException("No StageSubjectPort registered for loanType " + event.loanType());
        }

        // Before-state comes from the locked row (spec rule 14), never derived from the stage list.
        StageAuditState before = event.kind() == StageEventKind.START
            ? new StageAuditState(null, null, event.fromApplicationStatus())
            : new StageAuditState(event.fromStage(), event.fromStatus(), event.fromApplicationStatus());
        StageAuditState after = new StageAuditState(
            event.toStage(),
            event.toStatus(),
            event.applicationStatus());

        auditLogService.record(new AuditEvent(
            port.schemaName(),
            port.tableName(),
            event.applicationId(),
            AuditAction.STAGE,
            before,
            after,
            null));
    }

    record StageAuditState(String currentStage, StageStatus stageStatus, ApplicationStatus status) {
    }
}

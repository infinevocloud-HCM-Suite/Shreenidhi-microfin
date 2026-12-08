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
    private final StageList stageList;
    private final Map<LoanType, StageSubjectPort> ports = new EnumMap<>(LoanType.class);

    public StageAuditListener(
        AuditLogService auditLogService,
        StageList stageList,
        List<StageSubjectPort> portBeans
    ) {
        this.auditLogService = auditLogService;
        this.stageList = stageList;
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

        StageAuditState before = event.kind() == StageEventKind.START
            ? new StageAuditState(null, null, null)
            : new StageAuditState(
                event.fromStage(),
                event.fromStatus(),
                stageList.isLast(event.loanType(), event.fromStage())
                    ? ApplicationStatus.APPROVED
                    : ApplicationStatus.IN_PROGRESS);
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

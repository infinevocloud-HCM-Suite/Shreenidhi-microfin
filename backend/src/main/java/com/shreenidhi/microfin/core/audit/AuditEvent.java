package com.shreenidhi.microfin.core.audit;

import com.shreenidhi.microfin.core.audit.domain.AuditAction;

/** Payload for recording an audit log entry via {@link AuditLogService}. */
public record AuditEvent(
    String schema,
    String table,
    Long rowId,
    AuditAction action,
    Object before,
    Object after,
    String reason) {
}

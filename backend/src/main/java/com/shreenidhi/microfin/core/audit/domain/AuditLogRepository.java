package com.shreenidhi.microfin.core.audit.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link AuditLog}. */
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    List<AuditLog> findBySchemaNameAndTableNameAndRowIdOrderByAtAsc(String schemaName, String tableName, Long rowId);
}

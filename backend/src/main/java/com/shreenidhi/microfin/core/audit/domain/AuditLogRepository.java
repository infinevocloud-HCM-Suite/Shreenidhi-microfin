package com.shreenidhi.microfin.core.audit.domain;

import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link AuditLog}. */
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    List<AuditLog> findBySchemaNameAndTableNameAndRowIdOrderByAtAsc(String schemaName, String tableName, Long rowId);

    @Query("""
        select a from AuditLog a
        where a.schemaName = 'sn_core'
          and a.action = :action
          and a.tableName in :tables
          and (:tableName is null or a.tableName = :tableName)
          and (:rowId is null or a.rowId = :rowId)
        order by a.at desc, a.id desc
        """)
    Page<AuditLog> findSettingsHistory(
        @Param("action") AuditAction action,
        @Param("tables") Collection<String> tables,
        @Param("tableName") String tableName,
        @Param("rowId") Long rowId,
        Pageable pageable
    );

    @Query("""
        select distinct a.rowId from AuditLog a
        where a.schemaName = :schemaName
          and a.tableName = :tableName
          and a.action = :action
          and a.userId = :userId
          and a.rowId in :rowIds
        """)
    List<Long> findActedRowIds(
        @Param("schemaName") String schemaName,
        @Param("tableName") String tableName,
        @Param("action") AuditAction action,
        @Param("userId") Long userId,
        @Param("rowIds") Collection<Long> rowIds
    );
}

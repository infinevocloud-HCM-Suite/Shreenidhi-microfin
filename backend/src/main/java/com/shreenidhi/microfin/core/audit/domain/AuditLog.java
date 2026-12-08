package com.shreenidhi.microfin.core.audit.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Append-only entity and action audit log entry ({@code sn_core.audit_log}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "audit_log")
public class AuditLog extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "at", nullable = false)
    private LocalDateTime at;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "schema_name", nullable = false, length = 20)
    private String schemaName;

    @Column(name = "table_name", nullable = false, length = 64)
    private String tableName;

    @Column(name = "row_id", nullable = false)
    private Long rowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 30)
    private AuditAction action;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "before_json")
    private String beforeJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "after_json")
    private String afterJson;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "request_id", length = 64)
    private String requestId;
}

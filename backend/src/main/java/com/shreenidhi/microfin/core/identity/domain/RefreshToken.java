package com.shreenidhi.microfin.core.identity.domain;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import com.shreenidhi.microfin.core.auth.ClientKind;
import com.shreenidhi.microfin.core.auth.RevokeReason;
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

/** Issued JWT refresh token hash ({@code sn_core.refresh_token}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "refresh_token")
public class RefreshToken extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "login_id", nullable = false)
    private Long loginId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "family_id", nullable = false, length = 36)
    private String familyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "client_kind", nullable = false, length = 10)
    private ClientKind clientKind;

    @Enumerated(EnumType.STRING)
    @Column(name = "workspace", length = 10)
    private LoanType workspace;

    @Column(name = "token_hash", nullable = false, length = 128)
    private String tokenHash;

    @Column(name = "device", length = 120)
    private String device;

    @Column(name = "session_started_at", nullable = false)
    private LocalDateTime sessionStartedAt;

    @Column(name = "issued_at", nullable = false)
    private LocalDateTime issuedAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "revoke_reason", length = 30)
    private RevokeReason revokeReason;

    @Column(name = "ip", length = 45)
    private String ip;

    /** Revokes this token row while keeping {@code revoked_at} and {@code revoke_reason} paired. */
    public void revoke(RevokeReason reason, LocalDateTime at) {
        if (reason == null || at == null) {
            throw new IllegalArgumentException("reason and timestamp are required");
        }
        this.revokedAt = at;
        this.revokeReason = reason;
    }
}

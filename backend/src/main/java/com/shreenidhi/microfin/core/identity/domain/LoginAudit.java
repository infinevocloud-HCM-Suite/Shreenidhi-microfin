package com.shreenidhi.microfin.core.identity.domain;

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

/** Append-only authentication audit trail ({@code sn_core.login_audit}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "login_audit")
public class LoginAudit extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "login_id")
    private Long loginId;

    @Column(name = "username_tried", nullable = false, length = 60)
    private String usernameTried;

    @Enumerated(EnumType.STRING)
    @Column(name = "event", nullable = false, length = 30)
    private LoginEvent event;

    @Column(name = "ip", length = 45)
    private String ip;

    @Column(name = "at", nullable = false)
    private LocalDateTime at;
}

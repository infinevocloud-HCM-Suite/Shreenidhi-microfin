package com.shreenidhi.microfin.core.identity.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Named RBAC role ({@code sn_core.roles}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "roles")
public class Role extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, length = 40)
    private String code;

    @Column(name = "name", nullable = false, length = 80)
    private String name;

    @Column(name = "description", length = 255)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "loan_type", nullable = false, length = 30)
    private RoleLoanType loanType;

    @Column(name = "system_role", nullable = false)
    private boolean systemRole = false;

    @Column(name = "single_branch", nullable = false)
    private boolean singleBranch = false;

    @Column(name = "penalty_waive_limit", precision = 15, scale = 2)
    private BigDecimal penaltyWaiveLimit;

    @Column(name = "active", nullable = false)
    private boolean active = true;
}

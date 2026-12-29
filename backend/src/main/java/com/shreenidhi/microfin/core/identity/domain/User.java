package com.shreenidhi.microfin.core.identity.domain;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.SupportedLanguage;
import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Staff profile linked 1:1 to {@link UserLogin} ({@code sn_core.users}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "users")
public class User extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "login_id", nullable = false)
    private Long loginId;

    @Column(name = "first_name", nullable = false, length = 60)
    private String firstName;

    @Column(name = "last_name", length = 60)
    private String lastName;

    @Column(name = "employee_code", length = 20)
    private String employeeCode;

    @Column(name = "designation", length = 60)
    private String designation;

    @Enumerated(EnumType.STRING)
    @Column(name = "default_workspace", length = 30)
    private LoanType defaultWorkspace;

    @Enumerated(EnumType.STRING)
    @Column(name = "preferred_language", nullable = false, length = 10)
    private SupportedLanguage preferredLanguage = SupportedLanguage.en;

    @Column(name = "active", nullable = false)
    private boolean active = true;
}

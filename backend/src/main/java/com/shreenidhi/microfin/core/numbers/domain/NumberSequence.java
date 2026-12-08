package com.shreenidhi.microfin.core.numbers.domain;

import com.shreenidhi.microfin.common.LoanType;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Counter row per (kind, loan_type, branch_id, fy_code) ({@code sn_core.number_sequence}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "number_sequence")
public class NumberSequence extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 30)
    private NumberKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "loan_type", nullable = false, length = 30)
    private LoanType loanType;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "fy_code", nullable = false, length = 5)
    private String fyCode;

    @Column(name = "next_value", nullable = false)
    private long nextValue = 1L;
}

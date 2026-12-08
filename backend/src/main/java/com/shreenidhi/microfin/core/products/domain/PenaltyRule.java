package com.shreenidhi.microfin.core.products.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Penalty configuration attached 1:1 to a {@link LoanProduct} ({@code sn_core.penalty_rule}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "penalty_rule")
public class PenaltyRule extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private LoanProduct product;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_type", nullable = false, length = 30)
    private PenaltyRuleType ruleType;

    @Column(name = "amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal amount = BigDecimal.ZERO;

    @Column(name = "grace_days", nullable = false)
    private int graceDays;

    @Column(name = "cap_amount", precision = 15, scale = 2)
    private BigDecimal capAmount;

    @Column(name = "cap_percent_of_emi", precision = 9, scale = 4)
    private BigDecimal capPercentOfEmi;

    @Column(name = "stop_at_end_date", nullable = false)
    private boolean stopAtEndDate;

    @OneToMany(mappedBy = "penaltyRule", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("fromDay ASC")
    @BatchSize(size = 50)
    private List<PenaltySlab> slabs = new ArrayList<>();
}

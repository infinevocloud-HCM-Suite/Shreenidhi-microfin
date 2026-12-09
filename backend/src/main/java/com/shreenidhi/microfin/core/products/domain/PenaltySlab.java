package com.shreenidhi.microfin.core.products.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Day-band row for {@link PenaltyRuleType#PER_DAY_SLAB} ({@code sn_core.penalty_slab}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "penalty_slab")
public class PenaltySlab extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "penalty_rule_id", nullable = false)
    private PenaltyRule penaltyRule;

    @Column(name = "from_day", nullable = false)
    private int fromDay;

    @Column(name = "to_day")
    private Integer toDay;

    @Column(name = "amount_per_day", precision = 15, scale = 2)
    private BigDecimal amountPerDay;

    @Column(name = "flat_amount", precision = 15, scale = 2)
    private BigDecimal flatAmount;
}

package com.shreenidhi.microfin.core.products.domain;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.BatchSize;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Configurable loan product plan per loan type ({@code sn_core.loan_product}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "loan_product")
public class LoanProduct extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "loan_type", nullable = false, length = 30)
    private LoanType loanType;

    @Column(name = "code", nullable = false, length = 30)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "interest_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal interestRate;

    @Enumerated(EnumType.STRING)
    @Column(name = "rate_basis", nullable = false, length = 30)
    private RateBasis rateBasis;

    @Enumerated(EnumType.STRING)
    @Column(name = "interest_method", nullable = false, length = 30)
    private InterestMethod interestMethod = InterestMethod.FLAT;

    @Convert(converter = FrequencySetConverter.class)
    @Column(name = "allowed_frequencies", nullable = false, length = 60)
    private Set<RepaymentFrequency> allowedFrequencies = EnumSet.noneOf(RepaymentFrequency.class);

    @Column(name = "min_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal minAmount;

    @Column(name = "max_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal maxAmount;

    @Column(name = "processing_fee_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal processingFeePercent;

    @Column(name = "fee_gst_percent", precision = 9, scale = 4)
    private BigDecimal feeGstPercent;

    @Column(name = "grace_days", nullable = false)
    private int graceDays;

    @Column(name = "overdue_after_days", nullable = false)
    private int overdueAfterDays = 1;

    @Column(name = "npa_after_days", nullable = false)
    private int npaAfterDays = 90;

    @Column(name = "backdate_limit_days", nullable = false)
    private int backdateLimitDays;

    @Column(name = "foreclosure_rebate_cap_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal foreclosureRebateCapPercent = new BigDecimal("100.00");

    @Column(name = "max_active_loans_per_person", nullable = false)
    private int maxActiveLoansPerPerson = 1;

    @Column(name = "skip_sundays", nullable = false)
    private boolean skipSundays;

    @Column(name = "skip_holidays", nullable = false)
    private boolean skipHolidays;

    @Column(name = "allow_rate_override", nullable = false)
    private boolean allowRateOverride = true;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    @Column(name = "default_marker", length = 30, insertable = false, updatable = false)
    private String defaultMarker;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    @BatchSize(size = 50)
    private List<LoanProductRange> ranges = new ArrayList<>();

    @OneToOne(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    private PenaltyRule penaltyRule;

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("stageCode ASC, appliesTo ASC, documentType ASC")
    @BatchSize(size = 50)
    private List<ProductDocument> documents = new ArrayList<>();
}

package com.shreenidhi.microfin.business.applications.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/** Insert-only shop verification visit round in {@code sn_business.shop_verification}. */
@Entity
@Table(catalog = "sn_business", name = "shop_verification")
@Getter
@Setter
public class ShopVerification extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "round_no", nullable = false)
    private int roundNo;

    @Column(name = "visit_date", nullable = false)
    private LocalDate visitDate;

    @Column(name = "visited_by", nullable = false)
    private Long visitedBy;

    @Column(name = "visited_at", nullable = false)
    private LocalDateTime visitedAt;

    @Column(name = "address_verified", nullable = false)
    private boolean addressVerified;

    @Column(name = "activity_verified", nullable = false)
    private boolean activityVerified;

    @Column(name = "existence_verified", nullable = false)
    private boolean existenceVerified;

    @Enumerated(EnumType.STRING)
    @Column(name = "result", nullable = false, length = 20)
    private ShopVerificationResult result;

    @Enumerated(EnumType.STRING)
    @Column(name = "reject_cause", length = 20)
    private ShopRejectCause rejectCause;

    @Column(name = "remarks", nullable = false, length = 500)
    private String remarks;

    @Column(name = "latitude", precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(name = "longitude", precision = 9, scale = 6)
    private BigDecimal longitude;
}

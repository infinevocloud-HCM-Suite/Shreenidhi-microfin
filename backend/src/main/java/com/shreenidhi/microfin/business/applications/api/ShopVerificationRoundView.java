package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.ShopRejectCause;
import com.shreenidhi.microfin.business.applications.domain.ShopVerificationResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** One shop verification visit round in {@link ShopVerificationView}. */
public record ShopVerificationRoundView(
    Long id,
    int roundNo,
    LocalDate visitDate,
    Long visitedBy,
    String visitedByName,
    LocalDateTime visitedAt,
    boolean addressVerified,
    boolean activityVerified,
    boolean existenceVerified,
    ShopVerificationResult result,
    ShopRejectCause rejectCause,
    String remarks,
    BigDecimal latitude,
    BigDecimal longitude
) {
}

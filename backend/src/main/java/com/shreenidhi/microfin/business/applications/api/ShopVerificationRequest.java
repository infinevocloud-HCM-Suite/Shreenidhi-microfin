package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.ShopRejectCause;
import com.shreenidhi.microfin.business.applications.domain.ShopVerificationResult;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Request payload for {@code POST /api/business/applications/{id}/shop-verification}. */
public record ShopVerificationRequest(
    @NotNull Long version,
    LocalDate visitDate,
    @NotNull Boolean addressVerified,
    @NotNull Boolean activityVerified,
    @NotNull Boolean existenceVerified,
    @NotNull ShopVerificationResult result,
    ShopRejectCause rejectCause,
    @NotBlank @Size(min = 5, max = 500) String remarks,
    BigDecimal latitude,
    BigDecimal longitude
) {
}

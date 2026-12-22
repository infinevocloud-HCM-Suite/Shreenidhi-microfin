package com.shreenidhi.microfin.ledger.schedule;

import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.LoanPermissions;
import com.shreenidhi.microfin.ledger.schedule.api.RateBasis;
import com.shreenidhi.microfin.ledger.schedule.api.RateSource;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Single interest-rate resolver shared by {@link ScheduleService} (T-09) and business application submit/update
 * (T-34, spec §2 rule 6).
 */
public final class RateResolver {

    private static final BigDecimal MAX_MONTHLY_RATE = new BigDecimal("10");
    private static final BigDecimal MAX_ANNUAL_RATE = new BigDecimal("120");
    private static final int MAX_RATE_SCALE = 4;

    private RateResolver() {
    }

    public static EffectiveRate resolve(
        ProductTerms terms,
        BigDecimal requestedRate,
        RateBasis requestedBasis,
        CurrentUser user
    ) {
        Objects.requireNonNull(terms, "terms must not be null");
        Objects.requireNonNull(user, "user must not be null");

        BigDecimal productRate = terms.interestRate();
        RateBasis productBasis = LedgerEnums.of(terms.rateBasis());

        boolean differs = (requestedRate != null && requestedRate.compareTo(productRate) != 0)
            || (requestedBasis != null && requestedBasis != productBasis);
        if (!differs) {
            return new EffectiveRate(productRate, productBasis, RateSource.PRODUCT);
        }

        if (!user.hasAction(LoanPermissions.LOAN_RATE_OVERRIDE)) {
            throw new ForbiddenException(
                "RATE_OVERRIDE_NOT_ALLOWED",
                "User lacks " + LoanPermissions.LOAN_RATE_OVERRIDE + " to override interest rate");
        }
        if (!terms.allowRateOverride()) {
            throw new ScheduleException(
                ScheduleException.PRODUCT_RATE_LOCKED,
                "interestRate",
                "Product " + terms.code() + " does not allow rate override");
        }
        if (requestedRate == null) {
            throw new ScheduleException(
                ScheduleException.RATE_REQUIRED,
                "interestRate",
                "Interest rate is required when overriding rate basis");
        }

        RateBasis effectiveBasis = requestedBasis != null ? requestedBasis : productBasis;
        BigDecimal maxRate = effectiveBasis == RateBasis.MONTHLY ? MAX_MONTHLY_RATE : MAX_ANNUAL_RATE;
        if (requestedRate.compareTo(BigDecimal.ZERO) <= 0
                || requestedRate.compareTo(maxRate) > 0
                || requestedRate.stripTrailingZeros().scale() > MAX_RATE_SCALE) {
            throw new ScheduleException(
                ScheduleException.RATE_OUT_OF_RANGE,
                "interestRate",
                "Interest rate must be > 0, <= " + maxRate + " for " + effectiveBasis
                    + " basis, and have at most " + MAX_RATE_SCALE + " decimal places");
        }

        return new EffectiveRate(requestedRate, effectiveBasis, RateSource.OVERRIDE);
    }
}

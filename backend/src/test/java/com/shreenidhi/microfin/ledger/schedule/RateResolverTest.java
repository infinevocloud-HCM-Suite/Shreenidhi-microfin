package com.shreenidhi.microfin.ledger.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.schedule.api.RateSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link RateResolver} (T-34 spec §11 U1). */
class RateResolverTest {

    private static ProductTerms terms(boolean allowOverride) {
        return new ProductTerms(
            1L, LoanType.BUSINESS, "BL-STD", "Business Standard",
            new BigDecimal("1.5000"), RateBasis.MONTHLY, InterestMethod.FLAT,
            Set.of(RepaymentFrequency.DAILY),
            new BigDecimal("10000"), new BigDecimal("500000"),
            new BigDecimal("2.00"), new BigDecimal("18.00"),
            2, 1, 90, 7, 1, true, false, allowOverride, true,
            new BigDecimal("100.00"), LocalDate.of(2026, 1, 1)
        );
    }

    private static final CurrentUser NO_OVERRIDE = new CurrentUser(
        1L, "agent", "Agent", LoanType.BUSINESS, Set.of(1L), Set.of("pipeline.apply.act"));
    private static final CurrentUser WITH_OVERRIDE = new CurrentUser(
        2L, "mgr", "Manager", LoanType.BUSINESS, Set.of(1L), Set.of(LoanPermissions.LOAN_RATE_OVERRIDE));

    @Test // U1
    void resolveCoversProductDefaultEqualRateOverrideAndErrors() {
        EffectiveRate nullBoth = RateResolver.resolve(terms(true), null, null, NO_OVERRIDE);
        assertThat(nullBoth.source()).isEqualTo(RateSource.PRODUCT);
        assertThat(nullBoth.rate()).isEqualByComparingTo("1.5000");

        EffectiveRate equalRate = RateResolver.resolve(
            terms(false), new BigDecimal("1.50"), com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY, NO_OVERRIDE);
        assertThat(equalRate.source()).isEqualTo(RateSource.PRODUCT);

        EffectiveRate overridden = RateResolver.resolve(
            terms(true), new BigDecimal("2.00"), com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY, WITH_OVERRIDE);
        assertThat(overridden.source()).isEqualTo(RateSource.OVERRIDE);
        assertThat(overridden.rate()).isEqualByComparingTo("2.00");

        assertThatThrownBy(() -> RateResolver.resolve(terms(true), new BigDecimal("2"), null, NO_OVERRIDE))
            .isInstanceOf(ForbiddenException.class)
            .extracting(ex -> ((ForbiddenException) ex).getCode())
            .isEqualTo("RATE_OVERRIDE_NOT_ALLOWED");

        assertThatThrownBy(() -> RateResolver.resolve(terms(false), new BigDecimal("2"), null, WITH_OVERRIDE))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.PRODUCT_RATE_LOCKED);

        assertThatThrownBy(() -> RateResolver.resolve(
            terms(true), null, com.shreenidhi.microfin.ledger.domain.RateBasis.ANNUAL, WITH_OVERRIDE))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.RATE_REQUIRED);

        for (BigDecimal bad : new BigDecimal[]{new BigDecimal("10.5"), BigDecimal.ZERO, new BigDecimal("1.23456")}) {
            assertThatThrownBy(() -> RateResolver.resolve(
                terms(true), bad, com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY, WITH_OVERRIDE))
                .isInstanceOf(ScheduleException.class)
                .extracting(ex -> ((ScheduleException) ex).getCode())
                .isEqualTo(ScheduleException.RATE_OUT_OF_RANGE);
        }

        assertThatThrownBy(() -> RateResolver.resolve(
            terms(true), new BigDecimal("121"), com.shreenidhi.microfin.ledger.domain.RateBasis.ANNUAL, WITH_OVERRIDE))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.RATE_OUT_OF_RANGE);
    }
}

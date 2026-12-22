package com.shreenidhi.microfin.ledger.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.settings.CalendarService;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.schedule.api.QuoteRequestDto;
import com.shreenidhi.microfin.ledger.schedule.api.QuoteResponse;
import com.shreenidhi.microfin.ledger.schedule.api.RateSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Unit tests U15–U16 for {@link ScheduleService}. */
class ScheduleServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-01-15T04:30:00Z"); // 2026-01-15 10:00 IST

    private ProductCatalog productCatalog;
    private ScheduleService scheduleService;

    @BeforeEach
    void setUp() {
        productCatalog = mock(ProductCatalog.class);
        CalendarService calendarService = mock(CalendarService.class);
        BusinessLoanInstallmentRepository businessRepo = mock(BusinessLoanInstallmentRepository.class);
        GroupLoanInstallmentRepository groupRepo = mock(GroupLoanInstallmentRepository.class);
        scheduleService = new ScheduleService(
            productCatalog,
            calendarService,
            businessRepo,
            groupRepo,
            Clock.fixed(FIXED_NOW, AppTime.IST)
        );
    }

    @Test // U15
    void rateOverrideRules() {
        ProductTerms overrideAllowed = businessTerms(true, true);
        ProductTerms overrideDisabled = businessTerms(false, true);
        when(productCatalog.termsOf(1L)).thenReturn(overrideAllowed);
        when(productCatalog.termsOf(2L)).thenReturn(overrideDisabled);
        when(productCatalog.tenuresFor(1L, new BigDecimal("100000"))).thenReturn(List.of(12));
        when(productCatalog.tenuresFor(2L, new BigDecimal("100000"))).thenReturn(List.of(12));

        CurrentUser quoteOnlyUser = new CurrentUser(
            5L, "staff", "Staff", LoanType.BUSINESS, Set.of(1L), Set.of(LoanPermissions.LOAN_QUOTE));
        CurrentUser overrideUser = new CurrentUser(
            6L, "manager", "Manager", LoanType.BUSINESS, Set.of(1L),
            Set.of(LoanPermissions.LOAN_QUOTE, LoanPermissions.LOAN_RATE_OVERRIDE));

        assertThatThrownBy(() -> scheduleService.preview(
            new QuoteRequestDto(
                1L, new BigDecimal("100000"), 12, null, new BigDecimal("2"),
                com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY, null, null, null, false),
            quoteOnlyUser))
            .isInstanceOf(com.shreenidhi.microfin.common.error.ForbiddenException.class)
            .extracting(ex -> ((com.shreenidhi.microfin.common.error.ForbiddenException) ex).getCode())
            .isEqualTo("RATE_OVERRIDE_NOT_ALLOWED");

        assertThatThrownBy(() -> scheduleService.preview(
            new QuoteRequestDto(
                2L, new BigDecimal("100000"), 12, null, new BigDecimal("2"),
                com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY, null, null, null, false),
            overrideUser))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.PRODUCT_RATE_LOCKED);

        QuoteResponse bothEnabled = scheduleService.preview(
            new QuoteRequestDto(
                1L, new BigDecimal("100000"), 12, null, new BigDecimal("2"),
                com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY, null, null, null, false),
            overrideUser);
        assertThat(bothEnabled.rateSource()).isEqualTo(RateSource.OVERRIDE);
        assertThat(bothEnabled.interestRate()).isEqualByComparingTo("2");
        assertThat(bothEnabled.totalInterest()).isEqualByComparingTo("24000.00");

        assertThatThrownBy(() -> scheduleService.preview(
            new QuoteRequestDto(
                1L, new BigDecimal("100000"), 12, null, new BigDecimal("11"),
                com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY, null, null, null, false),
            overrideUser))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.RATE_OUT_OF_RANGE);

        assertThatThrownBy(() -> scheduleService.preview(
            new QuoteRequestDto(
                1L, new BigDecimal("100000"), 12, null, null,
                com.shreenidhi.microfin.ledger.domain.RateBasis.ANNUAL, null, null, null, false),
            overrideUser))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.RATE_REQUIRED);
    }

    @Test // U16
    void productChecks() {
        when(productCatalog.termsOf(1L)).thenReturn(businessTerms(true, true));
        when(productCatalog.termsOf(9L)).thenReturn(businessTerms(true, false));
        when(productCatalog.tenuresFor(1L, new BigDecimal("100000"))).thenReturn(List.of(12, 18));

        CurrentUser groupUser = new CurrentUser(
            5L, "guser", "Group User", LoanType.GROUP, Set.of(1L), Set.of(LoanPermissions.LOAN_QUOTE));
        CurrentUser businessUser = new CurrentUser(
            6L, "buser", "Biz User", LoanType.BUSINESS, Set.of(1L), Set.of(LoanPermissions.LOAN_QUOTE));

        assertThatThrownBy(() -> scheduleService.preview(
            new QuoteRequestDto(
                1L, new BigDecimal("100000"), 12, null, null, null, null, null, null, false),
            groupUser))
            .isInstanceOf(NotFoundException.class);

        assertThatThrownBy(() -> scheduleService.preview(
            new QuoteRequestDto(
                9L, new BigDecimal("100000"), 12, null, null, null, null, null, null, false),
            businessUser))
            .isInstanceOf(NotFoundException.class);

        assertThatThrownBy(() -> scheduleService.preview(
            new QuoteRequestDto(
                1L, new BigDecimal("1000.50"), 12, null, null, null, null, null, null, false),
            businessUser))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.WHOLE_RUPEES);

        assertThatThrownBy(() -> scheduleService.preview(
            new QuoteRequestDto(
                1L, new BigDecimal("500000"), 12, null, null, null, null, null, null, false),
            businessUser))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.AMOUNT_OUT_OF_RANGE);

        assertThatThrownBy(() -> scheduleService.preview(
            new QuoteRequestDto(
                1L, new BigDecimal("100000"), 7, null, null, null, null, null, null, false),
            businessUser))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.TENURE_NOT_ALLOWED);

        assertThatThrownBy(() -> scheduleService.preview(
            new QuoteRequestDto(
                1L, new BigDecimal("100000"), 12,
                com.shreenidhi.microfin.ledger.domain.RepaymentFrequency.WEEKLY,
                null, null, null, LocalDate.of(2026, 1, 20), null, false),
            businessUser))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.FREQUENCY_NOT_ALLOWED);

        assertThatThrownBy(() -> scheduleService.preview(
            new QuoteRequestDto(
                1L, new BigDecimal("100000"), 12, null, null, null,
                LocalDate.of(2026, 1, 16), null, null, false),
            businessUser))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.DATE_IN_FUTURE);
    }

    private static ProductTerms businessTerms(boolean allowRateOverride, boolean active) {
        return new ProductTerms(
            1L,
            LoanType.BUSINESS,
            "BL-STD",
            "Standard Business Loan",
            new BigDecimal("1.5000"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            Set.of(RepaymentFrequency.DAILY),
            new BigDecimal("1000.00"),
            new BigDecimal("300000.00"),
            new BigDecimal("3.0000"),
            null,
            0,
            1,
            90,
            0,
            1,
            false,
            false,
            allowRateOverride,
            active
        );
    }
}


package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.schedule.ScheduleException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for business application product, terms, and extra fields (T-34 spec §11 U3). */
class BusinessApplicationTermsTest {

    private static ProductTerms terms(long id, LocalDate effectiveFrom) {
        return new ProductTerms(
            id, LoanType.BUSINESS, "BL-STD", "Business Standard",
            new BigDecimal("1.5000"), RateBasis.MONTHLY, InterestMethod.FLAT,
            Set.of(RepaymentFrequency.DAILY),
            new BigDecimal("10000.00"), new BigDecimal("500000.00"),
            new BigDecimal("2.00"), new BigDecimal("18.00"),
            2, 1, 90, 7, 1, true, false, true, true,
            new BigDecimal("100.00"), effectiveFrom
        );
    }

    @Test // U3
    void termsAndExtraFieldValidation() {
        ProductCatalog catalog = mock(ProductCatalog.class);
        LocalDate today = LocalDate.of(2026, 4, 10);
        ProductTerms activeTerms = terms(2L, LocalDate.of(2026, 4, 1));
        when(catalog.termsOf(1L)).thenReturn(terms(1L, today.plusDays(1)));
        when(catalog.termsOf(2L)).thenReturn(activeTerms);
        when(catalog.tenuresFor(2L, new BigDecimal("50000"))).thenReturn(List.of(12, 24));

        assertThatThrownBy(() -> BusinessApplicationValidator.requireActiveBusinessProduct(catalog, 1L, today))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("PRODUCT_NOT_EFFECTIVE");

        assertThatThrownBy(() -> BusinessApplicationValidator.validateTerms(
            catalog, activeTerms, new BigDecimal("5000"), 12, null))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.AMOUNT_OUT_OF_RANGE);

        assertThatThrownBy(() -> BusinessApplicationValidator.validateTerms(
            catalog, activeTerms, new BigDecimal("600000"), 12, null))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.AMOUNT_OUT_OF_RANGE);

        assertThatThrownBy(() -> BusinessApplicationValidator.validateTerms(
            catalog, activeTerms, new BigDecimal("50000.50"), 12, null))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.WHOLE_RUPEES);

        assertThatThrownBy(() -> BusinessApplicationValidator.validateTerms(
            catalog, activeTerms, new BigDecimal("50000"), 18, null))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.TENURE_NOT_ALLOWED);

        assertThat(BusinessApplicationValidator.validateTerms(
            catalog, activeTerms, new BigDecimal("50000"), 12, null))
            .isEqualTo(RepaymentFrequency.DAILY);

        assertThatThrownBy(() -> BusinessApplicationValidator.validateTerms(
            catalog, activeTerms, new BigDecimal("50000"), 12, RepaymentFrequency.WEEKLY))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.FREQUENCY_NOT_ALLOWED);

        assertThatThrownBy(() -> BusinessApplicationValidator.validateExtraFields(
            false, false, null, null, null, new ArrayList<>()))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("TERMS_NOT_ACCEPTED");

        assertThatThrownBy(() -> BusinessApplicationValidator.validateExtraFields(
            true, true, null, null, null, new ArrayList<>()))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
                .anyMatch(e -> "existingLoanAmount".equals(e.field())));

        assertThatThrownBy(() -> BusinessApplicationValidator.validateExtraFields(
            true, false, null, new BigDecimal("-1.00"), null, new ArrayList<>()))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
                .anyMatch(e -> "monthlyIncome".equals(e.field())));
    }
}

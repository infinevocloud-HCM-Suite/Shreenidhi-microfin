package com.shreenidhi.microfin.core.products;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.products.domain.LoanProduct;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ProductCatalogImpl} {@code effectiveFrom} exposure (T-34 spec §11 U5). */
class ProductCatalogEffectiveFromTest {

    @Test // U5
    void termsOfExposesEffectiveFromAnd22ArgDefaultsToLocalDateMin() {
        LoanProductRepository repo = mock(LoanProductRepository.class);
        LoanProduct product = new LoanProduct();
        product.setId(7L);
        product.setLoanType(LoanType.BUSINESS);
        product.setCode("BL-TEST");
        product.setName("Business Test");
        product.setInterestRate(new BigDecimal("1.5000"));
        product.setRateBasis(RateBasis.MONTHLY);
        product.setInterestMethod(InterestMethod.FLAT);
        product.setAllowedFrequencies(Set.of(RepaymentFrequency.DAILY));
        product.setMinAmount(new BigDecimal("10000.00"));
        product.setMaxAmount(new BigDecimal("100000.00"));
        product.setProcessingFeePercent(new BigDecimal("2.00"));
        product.setFeeGstPercent(new BigDecimal("18.00"));
        product.setGraceDays(2);
        product.setOverdueAfterDays(1);
        product.setNpaAfterDays(90);
        product.setBackdateLimitDays(7);
        product.setMaxActiveLoansPerPerson(1);
        product.setSkipSundays(true);
        product.setSkipHolidays(false);
        product.setAllowRateOverride(true);
        product.setEffectiveFrom(LocalDate.of(2026, 5, 1));
        product.setActive(true);
        product.setForeclosureRebateCapPercent(new BigDecimal("100.00"));
        when(repo.findById(7L)).thenReturn(Optional.of(product));

        ProductCatalogImpl catalog = new ProductCatalogImpl(repo);
        ProductTerms terms = catalog.termsOf(7L);
        assertThat(terms.effectiveFrom()).isEqualTo(LocalDate.of(2026, 5, 1));

        ProductTerms compat = new ProductTerms(
            1L, LoanType.BUSINESS, "BL", "BL",
            BigDecimal.ONE, RateBasis.MONTHLY, InterestMethod.FLAT, Set.of(RepaymentFrequency.DAILY),
            BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO,
            0, 1, 90, 7, 1, true, false, true, true, new BigDecimal("100.00"));
        assertThat(compat.effectiveFrom()).isEqualTo(LocalDate.MIN);
    }
}

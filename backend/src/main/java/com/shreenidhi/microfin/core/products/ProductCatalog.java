package com.shreenidhi.microfin.core.products;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** Read-only loan product contract exposed to ledger, business, and group modules. */
public interface ProductCatalog {

    ProductTerms termsOf(Long productId);

    List<ProductTerms> productsFor(LoanType loanType);

    List<Integer> tenuresFor(Long productId, BigDecimal amount);

    PenaltyRuleView penaltyRuleOf(Long productId);

    List<DocumentRequirement> documentsFor(Long productId, String stageCode);

    record ProductTerms(
        Long productId,
        LoanType loanType,
        String code,
        String name,
        BigDecimal interestRate,
        RateBasis rateBasis,
        InterestMethod interestMethod,
        Set<RepaymentFrequency> allowedFrequencies,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        BigDecimal processingFeePercent,
        BigDecimal feeGstPercent,
        int graceDays,
        int overdueAfterDays,
        int npaAfterDays,
        int backdateLimitDays,
        int maxActiveLoansPerPerson,
        boolean skipSundays,
        boolean skipHolidays,
        boolean allowRateOverride,
        boolean active,
        BigDecimal foreclosureRebateCapPercent,
        LocalDate effectiveFrom
    ) {
        public ProductTerms(
            Long productId,
            LoanType loanType,
            String code,
            String name,
            BigDecimal interestRate,
            RateBasis rateBasis,
            InterestMethod interestMethod,
            Set<RepaymentFrequency> allowedFrequencies,
            BigDecimal minAmount,
            BigDecimal maxAmount,
            BigDecimal processingFeePercent,
            BigDecimal feeGstPercent,
            int graceDays,
            int overdueAfterDays,
            int npaAfterDays,
            int backdateLimitDays,
            int maxActiveLoansPerPerson,
            boolean skipSundays,
            boolean skipHolidays,
            boolean allowRateOverride,
            boolean active,
            BigDecimal foreclosureRebateCapPercent
        ) {
            this(
                productId, loanType, code, name, interestRate, rateBasis, interestMethod, allowedFrequencies,
                minAmount, maxAmount, processingFeePercent, feeGstPercent, graceDays, overdueAfterDays,
                npaAfterDays, backdateLimitDays, maxActiveLoansPerPerson, skipSundays, skipHolidays,
                allowRateOverride, active, foreclosureRebateCapPercent, LocalDate.MIN);
        }

        public ProductTerms(
            Long productId,
            LoanType loanType,
            String code,
            String name,
            BigDecimal interestRate,
            RateBasis rateBasis,
            InterestMethod interestMethod,
            Set<RepaymentFrequency> allowedFrequencies,
            BigDecimal minAmount,
            BigDecimal maxAmount,
            BigDecimal processingFeePercent,
            BigDecimal feeGstPercent,
            int graceDays,
            int overdueAfterDays,
            int npaAfterDays,
            int backdateLimitDays,
            int maxActiveLoansPerPerson,
            boolean skipSundays,
            boolean skipHolidays,
            boolean allowRateOverride,
            boolean active
        ) {
            this(
                productId, loanType, code, name, interestRate, rateBasis, interestMethod, allowedFrequencies,
                minAmount, maxAmount, processingFeePercent, feeGstPercent, graceDays, overdueAfterDays,
                npaAfterDays, backdateLimitDays, maxActiveLoansPerPerson, skipSundays, skipHolidays,
                allowRateOverride, active, new BigDecimal("100.00"), LocalDate.MIN);
        }
    }

    record PenaltyRuleView(
        PenaltyRuleType ruleType,
        BigDecimal amount,
        int graceDays,
        BigDecimal capAmount,
        BigDecimal capPercentOfEmi,
        boolean stopAtEndDate,
        List<PenaltySlabView> slabs
    ) {
    }

    record PenaltySlabView(
        int fromDay,
        Integer toDay,
        BigDecimal amountPerDay,
        BigDecimal flatAmount
    ) {
    }

    record DocumentRequirement(
        String stageCode,
        String documentType,
        DocumentAppliesTo appliesTo,
        boolean mandatory
    ) {
    }
}

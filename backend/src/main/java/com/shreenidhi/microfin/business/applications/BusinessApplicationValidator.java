package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.api.GuarantorInput;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.error.ValidationFailedException;
import com.shreenidhi.microfin.common.identity.IdentityRules;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.ProductValidator;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.schedule.ScheduleException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Stateless validation helpers for business application terms and guarantors (unit-tested in U3, U4). */
public final class BusinessApplicationValidator {

    private BusinessApplicationValidator() {
    }

    public record NormalizedGuarantor(
        int seqNo,
        String name,
        String phone,
        String aadhaarNumber,
        String panNumber,
        String relation,
        String relationOther,
        String occupation,
        String address
    ) {
    }

    public static ProductTerms requireActiveBusinessProduct(
        ProductCatalog productCatalog,
        Long productId,
        LocalDate today
    ) {
        ProductTerms terms;
        try {
            terms = productCatalog.termsOf(productId);
        } catch (NotFoundException ex) {
            throw new NotFoundException("LoanProduct", productId);
        }
        if (!terms.active() || terms.loanType() != LoanType.BUSINESS) {
            throw new NotFoundException("LoanProduct", productId);
        }
        if (terms.effectiveFrom() != null && terms.effectiveFrom().isAfter(today)) {
            throw new RuleViolationException(
                "PRODUCT_NOT_EFFECTIVE",
                "Product " + terms.code() + " is not effective until " + terms.effectiveFrom());
        }
        return terms;
    }

    public static RepaymentFrequency validateTerms(
        ProductCatalog productCatalog,
        ProductTerms terms,
        BigDecimal requestedAmount,
        Integer tenureMonths,
        RepaymentFrequency requestedFrequency
    ) {
        if (!ProductValidator.isWholeRupees(requestedAmount)) {
            throw new ScheduleException(
                ScheduleException.WHOLE_RUPEES,
                "requestedAmount",
                "Requested amount must be in whole rupees");
        }
        if (requestedAmount.compareTo(terms.minAmount()) < 0
                || requestedAmount.compareTo(terms.maxAmount()) > 0) {
            throw new ScheduleException(
                ScheduleException.AMOUNT_OUT_OF_RANGE,
                "requestedAmount",
                "Requested amount must be between " + terms.minAmount() + " and " + terms.maxAmount());
        }
        List<Integer> allowedTenures = productCatalog.tenuresFor(terms.productId(), requestedAmount);
        if (tenureMonths == null || !allowedTenures.contains(tenureMonths)) {
            throw new ScheduleException(
                ScheduleException.TENURE_NOT_ALLOWED,
                "tenureMonths",
                "Tenure " + tenureMonths + " months is not allowed for this loan amount");
        }
        RepaymentFrequency frequency = requestedFrequency != null
            ? requestedFrequency
            : RepaymentFrequency.DAILY;
        if (!terms.allowedFrequencies().contains(frequency)) {
            throw new ScheduleException(
                ScheduleException.FREQUENCY_NOT_ALLOWED,
                "repaymentFrequency",
                "Frequency " + frequency + " is not allowed on product " + terms.code());
        }
        return frequency;
    }

    public static void validateExtraFields(
        boolean termsAccepted,
        boolean hasExistingLoan,
        BigDecimal existingLoanAmount,
        BigDecimal monthlyIncome,
        Integer yearsInBusiness,
        List<FieldValidationError> errors
    ) {
        if (hasExistingLoan && (existingLoanAmount == null || existingLoanAmount.compareTo(BigDecimal.ZERO) <= 0)) {
            errors.add(new FieldValidationError(
                "existingLoanAmount", "REQUIRED", "Existing loan amount must be > 0 when hasExistingLoan is true"));
        }
        if (monthlyIncome != null && (monthlyIncome.compareTo(BigDecimal.ZERO) < 0 || monthlyIncome.scale() > 2)) {
            errors.add(new FieldValidationError(
                "monthlyIncome", "INVALID_AMOUNT", "Monthly income must be >= 0 with at most 2 decimals"));
        }
        if (yearsInBusiness != null && (yearsInBusiness < 0 || yearsInBusiness > 99)) {
            errors.add(new FieldValidationError(
                "yearsInBusiness", "OUT_OF_RANGE", "Years in business must be between 0 and 99"));
        }
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors);
        }
        if (!termsAccepted) {
            throw new RuleViolationException("TERMS_NOT_ACCEPTED", "Terms and conditions must be accepted");
        }
    }

    public static List<NormalizedGuarantor> validateGuarantors(
        List<GuarantorInput> inputs,
        LookupService lookupService,
        List<FieldValidationError> errors
    ) {
        if (inputs == null || inputs.isEmpty() || inputs.size() > 2) {
            if (!errors.isEmpty()) {
                throw new ValidationFailedException(errors);
            }
            throw new RuleViolationException(
                "GUARANTOR_COUNT_INVALID",
                "An application requires 1 or 2 guarantors");
        }

        List<NormalizedGuarantor> normalized = new ArrayList<>(inputs.size());
        Set<String> seenAadhaars = new HashSet<>();
        for (int i = 0; i < inputs.size(); i++) {
            GuarantorInput g = inputs.get(i);
            String prefix = "guarantors[" + i + "].";

            String phone = IdentityRules.normalizePhone(g.phone());
            String aadhaar = IdentityRules.normalizeAadhaar(g.aadhaarNumber());
            String pan = IdentityRules.normalizePan(g.panNumber());
            String relation = g.relation() == null ? "" : g.relation().trim().toUpperCase(Locale.ROOT);
            String relationOther = trimToNull(g.relationOther());

            if (!IdentityRules.isValidAadhaar(aadhaar)) {
                errors.add(new FieldValidationError(
                    prefix + "aadhaarNumber", "INVALID_AADHAAR", "Check the Aadhaar number; it is not valid"));
            }
            if (!IdentityRules.isValidPhone(phone)) {
                errors.add(new FieldValidationError(
                    prefix + "phone", "INVALID_PHONE", "Phone must be 10 digits starting with 6-9"));
            }
            if (pan != null && !IdentityRules.isValidPan(pan)) {
                errors.add(new FieldValidationError(
                    prefix + "panNumber", "INVALID_PAN", "PAN must match AAAAA9999A"));
            }
            if (relation.isEmpty() || !lookupService.exists("RELATION", relation)) {
                errors.add(new FieldValidationError(
                    prefix + "relation", "UNKNOWN_RELATION", "Relation is not an active RELATION lookup value"));
            } else if ("OTHER".equals(relation) && relationOther == null) {
                errors.add(new FieldValidationError(
                    prefix + "relationOther", "REQUIRED", "Specify relationOther when relation is OTHER"));
            }

            normalized.add(new NormalizedGuarantor(
                i + 1,
                g.name().trim(),
                phone,
                aadhaar,
                pan,
                relation,
                "OTHER".equals(relation) ? relationOther : null,
                trimToNull(g.occupation()),
                trimToNull(g.address())
            ));
        }

        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors);
        }

        for (NormalizedGuarantor g : normalized) {
            if (!seenAadhaars.add(g.aadhaarNumber())) {
                throw new RuleViolationException(
                    "DUPLICATE_GUARANTOR",
                    "Two guarantors on the same application cannot have the same Aadhaar");
            }
        }
        return normalized;
    }

    static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

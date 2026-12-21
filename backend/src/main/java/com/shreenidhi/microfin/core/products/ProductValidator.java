package com.shreenidhi.microfin.core.products;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.core.pipeline.domain.Stage;
import com.shreenidhi.microfin.core.pipeline.domain.StageRepository;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import com.shreenidhi.microfin.core.products.api.DocumentDto;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleDto;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import com.shreenidhi.microfin.core.products.api.ProductRequest;
import com.shreenidhi.microfin.core.products.api.RangeDto;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.products.api.SlabDto;
import com.shreenidhi.microfin.core.settings.LookupService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Validates loan product terms, ranges, penalty rules, and document checklists (T-32 rules 4–12). */
@Component
public class ProductValidator {

    private static final BigDecimal MAX_MONTHLY_RATE = new BigDecimal("10");
    private static final BigDecimal MAX_ANNUAL_RATE = new BigDecimal("120");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final int MIN_TENURE = 1;
    private static final int MAX_TENURE = 60;
    private static final int MAX_GRACE_DAYS = 28;
    private static final int MAX_RATE_SCALE = 4;

    private final StageRepository stageRepository;
    private final LookupService lookupService;

    public ProductValidator(StageRepository stageRepository, LookupService lookupService) {
        this.stageRepository = stageRepository;
        this.lookupService = lookupService;
    }

    /** Validates a full product create/update request against business rules 4–12. */
    public void validate(
        LoanType loanType,
        ProductRequest req,
        List<RangeDto> ranges,
        List<DocumentDto> documents
    ) {
        Set<String> validStages = stageRepository.findByLoanTypeOrderBySortOrderAsc(loanType).stream()
            .filter(Stage::isActive)
            .map(Stage::getCode)
            .collect(Collectors.toSet());
        validate(loanType, req, ranges, documents, validStages, code -> lookupService.exists("FILE_TYPE", code));
    }

    /** Pure validation entry point used by unit tests and service methods. */
    void validate(
        LoanType loanType,
        ProductRequest req,
        List<RangeDto> ranges,
        List<DocumentDto> documents,
        Set<String> validStages,
        Predicate<String> fileTypeExists
    ) {
        List<FieldValidationError> errors = new ArrayList<>();
        validateTerms(loanType, req, errors);
        validateRanges(req.minAmount(), req.maxAmount(), ranges, errors);
        validatePenalty(req.penalty(), errors);
        if (documents != null) {
            validateDocuments(loanType, documents, validStages, fileTypeExists, errors);
        }
        throwIfErrors(errors);
    }

    /** Validates only a range replacement against the product's min/max amount. */
    public void validateRangesOnly(BigDecimal productMin, BigDecimal productMax, List<RangeDto> ranges) {
        List<FieldValidationError> errors = new ArrayList<>();
        validateRanges(productMin, productMax, ranges, errors);
        throwIfErrors(errors);
    }

    /** Validates only a document checklist replacement against the product's loan type. */
    public void validateDocumentsOnly(LoanType loanType, List<DocumentDto> documents) {
        Set<String> validStages = stageRepository.findByLoanTypeOrderBySortOrderAsc(loanType).stream()
            .filter(Stage::isActive)
            .map(Stage::getCode)
            .collect(Collectors.toSet());
        List<FieldValidationError> errors = new ArrayList<>();
        validateDocuments(loanType, documents, validStages, code -> lookupService.exists("FILE_TYPE", code), errors);
        throwIfErrors(errors);
    }

    /** Collapses duplicates and sorts a range's tenures ascending. */
    public static List<Integer> normalizeTenures(List<Integer> tenures) {
        if (tenures == null) {
            return List.of();
        }
        return tenures.stream().distinct().sorted().toList();
    }

    /** Returns true when {@code amount} has no fractional paise. */
    public static boolean isWholeRupees(BigDecimal amount) {
        return amount != null && amount.stripTrailingZeros().scale() <= 0;
    }

    private void validateTerms(LoanType loanType, ProductRequest req, List<FieldValidationError> errors) {
        if (req.interestMethod() != null && req.interestMethod() != InterestMethod.FLAT) {
            errors.add(new FieldValidationError("interestMethod", "INVALID_METHOD", "Only FLAT interest is allowed"));
        }

        BigDecimal rate = req.interestRate();
        if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
            errors.add(new FieldValidationError("interestRate", "RATE_CAP", "Interest rate must be positive"));
        } else {
            if (rate.stripTrailingZeros().scale() > MAX_RATE_SCALE) {
                errors.add(new FieldValidationError("interestRate", "RATE_CAP", "Interest rate allows at most 4 decimals"));
            }
            BigDecimal cap = req.rateBasis() == RateBasis.MONTHLY ? MAX_MONTHLY_RATE : MAX_ANNUAL_RATE;
            if (rate.compareTo(cap) > 0) {
                errors.add(new FieldValidationError(
                    "interestRate", "RATE_CAP", "Interest rate exceeds cap of " + cap + " for " + req.rateBasis()));
            }
        }

        if (!isWholeRupees(req.minAmount()) || req.minAmount().compareTo(BigDecimal.ZERO) <= 0) {
            errors.add(new FieldValidationError(
                "minAmount", "INVALID_AMOUNT", "Minimum amount must be a positive whole rupee amount"));
        }
        if (!isWholeRupees(req.maxAmount()) || req.maxAmount().compareTo(BigDecimal.ZERO) <= 0) {
            errors.add(new FieldValidationError(
                "maxAmount", "INVALID_AMOUNT", "Maximum amount must be a positive whole rupee amount"));
        }
        if (req.minAmount() != null && req.maxAmount() != null && req.maxAmount().compareTo(req.minAmount()) < 0) {
            errors.add(new FieldValidationError(
                "maxAmount", "INVALID_AMOUNT", "Maximum amount must be >= minimum amount"));
        }

        BigDecimal fee = req.processingFeePercent();
        if (fee == null || fee.compareTo(BigDecimal.ZERO) <= 0 || fee.compareTo(HUNDRED) > 0
            || fee.stripTrailingZeros().scale() > MAX_RATE_SCALE) {
            errors.add(new FieldValidationError(
                "processingFeePercent", "INVALID_FEE", "Processing fee must be > 0 and <= 100 (up to 4 decimals)"));
        }

        BigDecimal gst = req.feeGstPercent();
        if (gst != null && (gst.compareTo(BigDecimal.ZERO) < 0 || gst.compareTo(HUNDRED) > 0
            || gst.stripTrailingZeros().scale() > MAX_RATE_SCALE)) {
            errors.add(new FieldValidationError(
                "feeGstPercent", "INVALID_FEE", "Fee GST percent must be between 0 and 100"));
        }

        if (req.graceDays() == null || req.graceDays() < 0 || req.graceDays() > MAX_GRACE_DAYS) {
            errors.add(new FieldValidationError("graceDays", "INVALID_DAYS", "Grace days must be 0..28"));
        }
        if (req.overdueAfterDays() == null || req.overdueAfterDays() < 1) {
            errors.add(new FieldValidationError("overdueAfterDays", "INVALID_DAYS", "Overdue days must be >= 1"));
        }
        if (req.npaAfterDays() == null
            || (req.overdueAfterDays() != null && req.npaAfterDays() <= req.overdueAfterDays())) {
            errors.add(new FieldValidationError(
                "npaAfterDays", "INVALID_DAYS", "NPA days must be greater than overdue days"));
        }
        if (req.backdateLimitDays() == null || req.backdateLimitDays() < 0) {
            errors.add(new FieldValidationError(
                "backdateLimitDays", "INVALID_DAYS", "Back-date limit must be >= 0"));
        }
        BigDecimal rebateCap = req.foreclosureRebateCapPercent();
        if (rebateCap != null && (rebateCap.compareTo(BigDecimal.ZERO) < 0
            || rebateCap.compareTo(HUNDRED) > 0
            || rebateCap.stripTrailingZeros().scale() > Money.SCALE)) {
            errors.add(new FieldValidationError(
                "foreclosureRebateCapPercent",
                "INVALID_REBATE_CAP",
                "Foreclosure rebate cap must be between 0 and 100 (up to 2 decimals)"));
        }
        if (req.maxActiveLoansPerPerson() == null || req.maxActiveLoansPerPerson() < 1) {
            errors.add(new FieldValidationError(
                "maxActiveLoansPerPerson", "INVALID_LIMIT", "Max active loans per person must be >= 1"));
        }

        if (req.allowedFrequencies() == null || req.allowedFrequencies().isEmpty()) {
            errors.add(new FieldValidationError(
                "allowedFrequencies", "INVALID_FREQUENCY", "At least one repayment frequency is required"));
        } else if (loanType == LoanType.BUSINESS
            && !req.allowedFrequencies().equals(Set.of(RepaymentFrequency.DAILY))) {
            errors.add(new FieldValidationError(
                "allowedFrequencies", "INVALID_FREQUENCY", "Business products allow DAILY repayment only"));
        }
    }

    private void validateRanges(
        BigDecimal productMin,
        BigDecimal productMax,
        List<RangeDto> ranges,
        List<FieldValidationError> errors
    ) {
        if (ranges == null || ranges.isEmpty()) {
            errors.add(new FieldValidationError("ranges", "RANGES_MISMATCH", "At least one amount range is required"));
            return;
        }

        record IndexedRange(int originalIndex, RangeDto dto) { }

        List<IndexedRange> indexed = new ArrayList<>(ranges.size());
        for (int i = 0; i < ranges.size(); i++) {
            indexed.add(new IndexedRange(i, ranges.get(i)));
        }
        indexed.sort(Comparator.comparing(
            r -> r.dto().minAmount() == null ? BigDecimal.ZERO : r.dto().minAmount()));

        for (IndexedRange item : indexed) {
            int row = item.originalIndex();
            RangeDto r = item.dto();
            String prefix = "ranges[" + row + "]";
            if (!isWholeRupees(r.minAmount()) || r.minAmount().compareTo(BigDecimal.ZERO) <= 0) {
                errors.add(new FieldValidationError(
                    prefix + ".minAmount", "INVALID_RANGES", "Row " + (row + 1) + ": minAmount must be positive whole rupees"));
            }
            if (!isWholeRupees(r.maxAmount()) || r.maxAmount().compareTo(BigDecimal.ZERO) <= 0) {
                errors.add(new FieldValidationError(
                    prefix + ".maxAmount", "INVALID_RANGES", "Row " + (row + 1) + ": maxAmount must be positive whole rupees"));
            }
            if (r.minAmount() != null && r.maxAmount() != null && r.maxAmount().compareTo(r.minAmount()) < 0) {
                errors.add(new FieldValidationError(
                    prefix + ".maxAmount", "INVALID_RANGES", "Row " + (row + 1) + ": maxAmount must be >= minAmount"));
            }
            if (r.tenuresMonths() == null || r.tenuresMonths().isEmpty()) {
                errors.add(new FieldValidationError(
                    prefix + ".tenuresMonths", "INVALID_RANGES", "Row " + (row + 1) + ": at least one tenure is required"));
            } else {
                for (Integer t : r.tenuresMonths()) {
                    if (t == null || t < MIN_TENURE || t > MAX_TENURE) {
                        errors.add(new FieldValidationError(
                            prefix + ".tenuresMonths", "INVALID_RANGES",
                            "Row " + (row + 1) + ": tenures must be between 1 and 60 months"));
                        break;
                    }
                }
            }
        }

        RangeDto first = indexed.getFirst().dto();
        if (productMin != null && first.minAmount() != null && first.minAmount().compareTo(productMin) != 0) {
            errors.add(new FieldValidationError(
                "ranges[" + indexed.getFirst().originalIndex() + "].minAmount",
                "RANGES_MISMATCH",
                "First range must start at product minAmount " + Money.scale(productMin)));
        }

        for (int i = 1; i < indexed.size(); i++) {
            RangeDto prev = indexed.get(i - 1).dto();
            IndexedRange currItem = indexed.get(i);
            RangeDto curr = currItem.dto();
            if (prev.maxAmount() != null && curr.minAmount() != null) {
                BigDecimal expected = prev.maxAmount().add(BigDecimal.ONE);
                if (curr.minAmount().compareTo(expected) != 0) {
                    errors.add(new FieldValidationError(
                        "ranges[" + currItem.originalIndex() + "].minAmount",
                        "RANGES_MISMATCH",
                        "Row " + (currItem.originalIndex() + 1) + ": expected minAmount "
                            + Money.scale(expected) + " (previous max + 1)"));
                }
            }
        }

        RangeDto last = indexed.getLast().dto();
        if (productMax != null && last.maxAmount() != null && last.maxAmount().compareTo(productMax) != 0) {
            errors.add(new FieldValidationError(
                "ranges[" + indexed.getLast().originalIndex() + "].maxAmount",
                "RANGES_MISMATCH",
                "Last range must end at product maxAmount " + Money.scale(productMax)));
        }
    }

    private void validatePenalty(PenaltyRuleDto penalty, List<FieldValidationError> errors) {
        if (penalty == null || penalty.ruleType() == null) {
            errors.add(new FieldValidationError("penalty", "INVALID_PENALTY", "Penalty rule is required"));
            return;
        }
        if (penalty.graceDays() == null || penalty.graceDays() < 0 || penalty.graceDays() > MAX_GRACE_DAYS) {
            errors.add(new FieldValidationError("penalty.graceDays", "INVALID_PENALTY", "Penalty grace days must be 0..28"));
        }
        if (penalty.capAmount() != null && penalty.capAmount().compareTo(BigDecimal.ZERO) < 0) {
            errors.add(new FieldValidationError("penalty.capAmount", "INVALID_PENALTY", "Penalty cap amount must be >= 0"));
        }
        if (penalty.capPercentOfEmi() != null && (penalty.capPercentOfEmi().compareTo(BigDecimal.ZERO) < 0
            || penalty.capPercentOfEmi().compareTo(HUNDRED) > 0)) {
            errors.add(new FieldValidationError(
                "penalty.capPercentOfEmi", "INVALID_PENALTY", "Penalty cap % of EMI must be 0..100"));
        }

        PenaltyRuleType type = penalty.ruleType();
        if (penalty.amount() != null && penalty.amount().compareTo(BigDecimal.ZERO) < 0) {
            errors.add(new FieldValidationError("penalty.amount", "INVALID_PENALTY", "Penalty amount must be >= 0"));
        }
        if (type == PenaltyRuleType.MONTHLY_FLAT || type == PenaltyRuleType.PER_MISSED_INSTALMENT) {
            if (penalty.amount() == null) {
                errors.add(new FieldValidationError(
                    "penalty.amount", "INVALID_PENALTY", "Penalty amount is required for " + type));
            }
            if (penalty.slabs() != null && !penalty.slabs().isEmpty()) {
                errors.add(new FieldValidationError(
                    "penalty.slabs", "INVALID_PENALTY", "Slabs are only allowed for PER_DAY_SLAB"));
            }
        } else if (type == PenaltyRuleType.NONE) {
            if (penalty.slabs() != null && !penalty.slabs().isEmpty()) {
                errors.add(new FieldValidationError(
                    "penalty.slabs", "INVALID_PENALTY", "Slabs are not allowed when ruleType is NONE"));
            }
        } else if (type == PenaltyRuleType.PER_DAY_SLAB) {
            validateSlabs(penalty.slabs(), errors);
        }
    }

    private void validateSlabs(List<SlabDto> slabs, List<FieldValidationError> errors) {
        if (slabs == null || slabs.isEmpty()) {
            errors.add(new FieldValidationError("penalty.slabs", "INVALID_PENALTY", "PER_DAY_SLAB requires at least one slab"));
            return;
        }
        record IndexedSlab(int originalIndex, SlabDto dto) { }

        List<IndexedSlab> indexed = new ArrayList<>(slabs.size());
        for (int i = 0; i < slabs.size(); i++) {
            indexed.add(new IndexedSlab(i, slabs.get(i)));
        }
        indexed.sort(Comparator.comparingInt(s -> s.dto().fromDay() == null ? 0 : s.dto().fromDay()));

        for (int i = 0; i < indexed.size(); i++) {
            int row = indexed.get(i).originalIndex();
            SlabDto s = indexed.get(i).dto();
            String prefix = "penalty.slabs[" + row + "]";
            if (s.fromDay() == null || s.fromDay() < 1) {
                errors.add(new FieldValidationError(prefix + ".fromDay", "INVALID_PENALTY", "fromDay must be >= 1"));
            }
            if (s.toDay() == null && i < indexed.size() - 1) {
                errors.add(new FieldValidationError(
                    prefix + ".toDay", "INVALID_PENALTY", "Only the last slab may omit toDay"));
            }
            if (s.fromDay() != null && s.toDay() != null && s.toDay() < s.fromDay()) {
                errors.add(new FieldValidationError(prefix + ".toDay", "INVALID_PENALTY", "toDay must be >= fromDay"));
            }
            boolean hasPerDay = s.amountPerDay() != null;
            boolean hasFlat = s.flatAmount() != null;
            if (hasPerDay == hasFlat) {
                errors.add(new FieldValidationError(
                    prefix, "INVALID_PENALTY", "Exactly one of amountPerDay or flatAmount must be set"));
            }
            if (hasPerDay && s.amountPerDay().compareTo(BigDecimal.ZERO) < 0) {
                errors.add(new FieldValidationError(prefix + ".amountPerDay", "INVALID_PENALTY", "amountPerDay must be >= 0"));
            }
            if (hasFlat && s.flatAmount().compareTo(BigDecimal.ZERO) < 0) {
                errors.add(new FieldValidationError(prefix + ".flatAmount", "INVALID_PENALTY", "flatAmount must be >= 0"));
            }
        }

        SlabDto first = indexed.getFirst().dto();
        if (first.fromDay() != null && first.fromDay() != 1) {
            errors.add(new FieldValidationError(
                "penalty.slabs[" + indexed.getFirst().originalIndex() + "].fromDay",
                "INVALID_PENALTY",
                "First penalty slab must start at day 1"));
        }

        for (int i = 1; i < indexed.size(); i++) {
            SlabDto prev = indexed.get(i - 1).dto();
            IndexedSlab currItem = indexed.get(i);
            SlabDto curr = currItem.dto();
            if (prev.toDay() != null && curr.fromDay() != null && curr.fromDay() != prev.toDay() + 1) {
                errors.add(new FieldValidationError(
                    "penalty.slabs[" + currItem.originalIndex() + "].fromDay",
                    "INVALID_PENALTY",
                    "Penalty slabs must be contiguous (expected fromDay " + (prev.toDay() + 1) + ")"));
            }
        }
    }

    private void validateDocuments(
        LoanType loanType,
        List<DocumentDto> documents,
        Set<String> validStages,
        Predicate<String> fileTypeExists,
        List<FieldValidationError> errors
    ) {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < documents.size(); i++) {
            DocumentDto d = documents.get(i);
            String prefix = "documents[" + i + "]";
            if (d.stageCode() == null || !validStages.contains(d.stageCode())) {
                errors.add(new FieldValidationError(
                    prefix + ".stageCode", "INVALID_DOCUMENT", "Unknown stageCode for " + loanType + ": " + d.stageCode()));
            }
            if (d.documentType() == null || !fileTypeExists.test(d.documentType())) {
                errors.add(new FieldValidationError(
                    prefix + ".documentType", "INVALID_DOCUMENT", "Unknown FILE_TYPE documentType: " + d.documentType()));
            }
            if (d.appliesTo() == DocumentAppliesTo.NOMINEE && loanType != LoanType.GROUP) {
                errors.add(new FieldValidationError(
                    prefix + ".appliesTo", "INVALID_DOCUMENT", "NOMINEE documents apply only to GROUP products"));
            }
            if ((d.appliesTo() == DocumentAppliesTo.GUARANTOR || d.appliesTo() == DocumentAppliesTo.SHOP)
                && loanType != LoanType.BUSINESS) {
                errors.add(new FieldValidationError(
                    prefix + ".appliesTo", "INVALID_DOCUMENT", d.appliesTo() + " documents apply only to BUSINESS products"));
            }
            String key = d.stageCode() + "|" + d.documentType() + "|" + d.appliesTo();
            if (!seen.add(key)) {
                errors.add(new FieldValidationError(
                    prefix, "INVALID_DOCUMENT", "Duplicate document requirement: " + key));
            }
        }
    }

    private static void throwIfErrors(List<FieldValidationError> errors) {
        if (errors.isEmpty()) {
            return;
        }
        FieldValidationError primary = errors.getFirst();
        throw new RuleViolationException(primary.code(), primary.message(), errors);
    }
}

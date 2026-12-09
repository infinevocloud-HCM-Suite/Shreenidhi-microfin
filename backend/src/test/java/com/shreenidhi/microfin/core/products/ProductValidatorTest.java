package com.shreenidhi.microfin.core.products;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolationException;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class ProductValidatorTest {

    private static final Set<String> BL_STAGES = Set.of(
        "APPLY", "DOCUMENTS", "TELE_VERIFICATION", "FEE", "SHOP_VERIFICATION", "DISBURSEMENT");
    private static final Set<String> GL_STAGES = Set.of(
        "APPLY", "DOCUMENTS", "TELE_VERIFICATION", "FEE", "DISBURSEMENT");
    private static final Predicate<String> FILE_TYPES = Set.of(
        "PHOTO", "AADHAAR", "PAN", "ADDRESS_PROOF", "SIGNATURE", "BANK_STATEMENT", "CHEQUE", "SHOP_FRONT", "SHOP_INSIDE",
        "OTHER")::contains;

    private final ProductValidator validator = new ProductValidator(
        Mockito.mock(StageRepository.class), Mockito.mock(LookupService.class));

    @Test // U1
    void enforcesInterestRateCapsAndPositivity() {
        assertThatCode(() -> validator.validate(
            LoanType.BUSINESS,
            requestWithRate("10.0000", RateBasis.MONTHLY),
            legacyRanges(),
            List.of(),
            BL_STAGES,
            FILE_TYPES))
            .doesNotThrowAnyException();

        assertThatThrownBy(() -> validator.validate(
            LoanType.BUSINESS,
            requestWithRate("10.0001", RateBasis.MONTHLY),
            legacyRanges(),
            List.of(),
            BL_STAGES,
            FILE_TYPES))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("RATE_CAP");

        assertThatCode(() -> validator.validate(
            LoanType.BUSINESS,
            requestWithRate("120.0000", RateBasis.ANNUAL),
            legacyRanges(),
            List.of(),
            BL_STAGES,
            FILE_TYPES))
            .doesNotThrowAnyException();

        assertThatThrownBy(() -> validator.validate(
            LoanType.BUSINESS,
            requestWithRate("120.0001", RateBasis.ANNUAL),
            legacyRanges(),
            List.of(),
            BL_STAGES,
            FILE_TYPES))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("RATE_CAP");

        assertThatThrownBy(() -> validator.validate(
            LoanType.BUSINESS,
            requestWithRate("0", RateBasis.MONTHLY),
            legacyRanges(),
            List.of(),
            BL_STAGES,
            FILE_TYPES))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("RATE_CAP");
    }

    @Test // U2
    void validatesRangeContiguityBoundsTenuresAndNormalization() {
        assertThatCode(() -> validator.validate(
            LoanType.BUSINESS,
            baseRequest().build(),
            legacyRanges(),
            List.of(),
            BL_STAGES,
            FILE_TYPES))
            .doesNotThrowAnyException();

        // Gap after row 1
        assertRangeFailsWithField(List.of(
            range("1", "100000", List.of(12)),
            range("100002", "300000", List.of(12, 15))
        ), "ranges[1].minAmount");

        // Overlap
        assertRangeFailsWithField(List.of(
            range("1", "100000", List.of(12)),
            range("100000", "300000", List.of(12, 15))
        ), "ranges[1].minAmount");

        // First != minAmount
        assertRangeFailsWithField(List.of(
            range("2", "300000", List.of(12))
        ), "ranges[0].minAmount");

        // Last != maxAmount
        assertRangeFailsWithField(List.of(
            range("1", "299999", List.of(12))
        ), "ranges[0].maxAmount");

        // Tenure 0 or 61 or empty
        assertRangeFailsWithField(List.of(range("1", "300000", List.of(0, 12))), "ranges[0].tenuresMonths");
        assertRangeFailsWithField(List.of(range("1", "300000", List.of(61))), "ranges[0].tenuresMonths");
        assertRangeFailsWithField(List.of(range("1", "300000", List.of())), "ranges[0].tenuresMonths");

        // max < min
        assertRangeFailsWithField(List.of(range("100", "50", List.of(12))), "ranges[0].maxAmount");

        assertThat(ProductValidator.normalizeTenures(List.of(18, 12, 18, 15, 12)))
            .containsExactly(12, 15, 18);
    }

    @Test // U3
    void validatesPenaltyRulesAndSlabs() {
        ProductRequest negativeFlat = baseRequest()
            .penalty(new PenaltyRuleDto(PenaltyRuleType.MONTHLY_FLAT, new BigDecimal("-1.00"), 0, null, null, false, List.of()))
            .build();
        assertThatThrownBy(() -> validator.validate(
            LoanType.BUSINESS, negativeFlat, legacyRanges(), List.of(), BL_STAGES, FILE_TYPES))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "INVALID_PENALTY");

        // review 2026-12-09: a negative amount is refused for PER_DAY_SLAB too (rule 11: amount >= 0)
        ProductRequest negativeSlabAmount = baseRequest()
            .allowedFrequencies(Set.of(RepaymentFrequency.WEEKLY))
            .penalty(new PenaltyRuleDto(PenaltyRuleType.PER_DAY_SLAB, new BigDecimal("-1.00"), 0, null, null, false, List.of(
                new SlabDto(1, null, new BigDecimal("5.00"), null))))
            .build();
        assertThatThrownBy(() -> validator.validate(
            LoanType.GROUP, negativeSlabAmount, legacyRanges(), List.of(), GL_STAGES, FILE_TYPES))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "INVALID_PENALTY");

        // Valid 3 slabs
        ProductRequest validSlabs = baseRequest()
            .allowedFrequencies(Set.of(RepaymentFrequency.WEEKLY))
            .penalty(new PenaltyRuleDto(PenaltyRuleType.PER_DAY_SLAB, BigDecimal.ZERO, 0, null, null, false, List.of(
                new SlabDto(1, 7, new BigDecimal("5.00"), null),
                new SlabDto(8, 30, new BigDecimal("10.00"), null),
                new SlabDto(31, null, null, new BigDecimal("300.00"))
            )))
            .build();
        assertThatCode(() -> validator.validate(
            LoanType.GROUP, validSlabs, legacyRanges(), List.of(), GL_STAGES, FILE_TYPES))
            .doesNotThrowAnyException();

        // Gap: 1-7 then 9-30
        assertPenaltyFails(List.of(
            new SlabDto(1, 7, new BigDecimal("5"), null),
            new SlabDto(9, 30, new BigDecimal("10"), null)
        ));

        // Two open-ended slabs
        assertPenaltyFails(List.of(
            new SlabDto(1, null, new BigDecimal("5"), null),
            new SlabDto(8, null, null, new BigDecimal("300"))
        ));

        // Both amounts set
        assertPenaltyFails(List.of(
            new SlabDto(1, 7, new BigDecimal("5"), new BigDecimal("10"))
        ));

        // First slab starts at day 2
        assertPenaltyFails(List.of(
            new SlabDto(2, 7, new BigDecimal("5"), null)
        ));
    }

    @Test // U4
    void validatesDaysFeesFrequenciesAndDocumentAppliesTo() {
        // Grace 29
        assertFails(LoanType.BUSINESS, baseRequest().graceDays(29).build(), List.of(), BL_STAGES);

        // NPA <= overdue
        assertFails(LoanType.BUSINESS, baseRequest().overdueAfterDays(10).npaAfterDays(10).build(), List.of(), BL_STAGES);

        // Fee 0 and 100.01 fail, 100 ok
        assertFails(LoanType.BUSINESS, baseRequest().processingFeePercent(BigDecimal.ZERO).build(), List.of(), BL_STAGES);
        assertFails(LoanType.BUSINESS, baseRequest().processingFeePercent(new BigDecimal("100.01")).build(), List.of(), BL_STAGES);
        assertThatCode(() -> validator.validate(
            LoanType.BUSINESS,
            baseRequest().processingFeePercent(new BigDecimal("100")).build(),
            legacyRanges(),
            List.of(),
            BL_STAGES,
            FILE_TYPES))
            .doesNotThrowAnyException();

        // Business with WEEKLY fails
        assertFails(
            LoanType.BUSINESS,
            baseRequest().allowedFrequencies(Set.of(RepaymentFrequency.WEEKLY)).build(),
            List.of(),
            BL_STAGES);

        // NOMINEE document on BUSINESS fails
        assertFails(
            LoanType.BUSINESS,
            baseRequest().build(),
            List.of(new DocumentDto("APPLY", "AADHAAR", DocumentAppliesTo.NOMINEE, true)),
            BL_STAGES);

        // SHOP document on GROUP fails
        assertFails(
            LoanType.GROUP,
            baseRequest().allowedFrequencies(Set.of(RepaymentFrequency.WEEKLY)).build(),
            List.of(new DocumentDto("APPLY", "SHOP_FRONT", DocumentAppliesTo.SHOP, true)),
            GL_STAGES);
    }

    private void assertRangeFailsWithField(List<RangeDto> ranges, String expectedField) {
        assertThatThrownBy(() -> validator.validate(
            LoanType.BUSINESS, baseRequest().build(), ranges, List.of(), BL_STAGES, FILE_TYPES))
            .isInstanceOf(RuleViolationException.class)
            .satisfies(ex -> assertThat(((RuleViolationException) ex).getErrors())
                .anyMatch(e -> e.field().equals(expectedField)));
    }

    private void assertPenaltyFails(List<SlabDto> slabs) {
        ProductRequest req = baseRequest()
            .allowedFrequencies(Set.of(RepaymentFrequency.WEEKLY))
            .penalty(new PenaltyRuleDto(PenaltyRuleType.PER_DAY_SLAB, BigDecimal.ZERO, 0, null, null, false, slabs))
            .build();
        assertThatThrownBy(() -> validator.validate(
            LoanType.GROUP, req, legacyRanges(), List.of(), GL_STAGES, FILE_TYPES))
            .isInstanceOf(RuleViolationException.class);
    }

    private void assertFails(LoanType type, ProductRequest req, List<DocumentDto> docs, Set<String> stages) {
        assertThatThrownBy(() -> validator.validate(type, req, legacyRanges(), docs, stages, FILE_TYPES))
            .isInstanceOf(RuleViolationException.class);
    }

    private static ProductRequest requestWithRate(String rate, RateBasis basis) {
        return baseRequest().interestRate(new BigDecimal(rate)).rateBasis(basis).build();
    }

    private static List<RangeDto> legacyRanges() {
        return List.of(
            range("1", "100000", List.of(12)),
            range("100001", "150000", List.of(12, 15)),
            range("150001", "200000", List.of(12, 15, 18)),
            range("200001", "250000", List.of(12, 15, 18, 21)),
            range("250001", "300000", List.of(12, 15, 18, 21, 24))
        );
    }

    private static RangeDto range(String min, String max, List<Integer> tenures) {
        return new RangeDto(new BigDecimal(min), new BigDecimal(max), tenures);
    }

    private static RequestBuilder baseRequest() {
        return new RequestBuilder();
    }

    private static final class RequestBuilder {
        private BigDecimal interestRate = new BigDecimal("1.5000");
        private RateBasis rateBasis = RateBasis.MONTHLY;
        private Set<RepaymentFrequency> allowedFrequencies = Set.of(RepaymentFrequency.DAILY);
        private BigDecimal processingFeePercent = new BigDecimal("5.0000");
        private int graceDays = 0;
        private int overdueAfterDays = 1;
        private int npaAfterDays = 90;
        private PenaltyRuleDto penalty = new PenaltyRuleDto(
            PenaltyRuleType.MONTHLY_FLAT, new BigDecimal("500.00"), 0, null, null, false, List.of());

        RequestBuilder interestRate(BigDecimal interestRate) {
            this.interestRate = interestRate;
            return this;
        }

        RequestBuilder rateBasis(RateBasis rateBasis) {
            this.rateBasis = rateBasis;
            return this;
        }

        RequestBuilder allowedFrequencies(Set<RepaymentFrequency> allowedFrequencies) {
            this.allowedFrequencies = allowedFrequencies;
            return this;
        }

        RequestBuilder processingFeePercent(BigDecimal processingFeePercent) {
            this.processingFeePercent = processingFeePercent;
            return this;
        }

        RequestBuilder graceDays(int graceDays) {
            this.graceDays = graceDays;
            return this;
        }

        RequestBuilder overdueAfterDays(int overdueAfterDays) {
            this.overdueAfterDays = overdueAfterDays;
            return this;
        }

        RequestBuilder npaAfterDays(int npaAfterDays) {
            this.npaAfterDays = npaAfterDays;
            return this;
        }

        RequestBuilder penalty(PenaltyRuleDto penalty) {
            this.penalty = penalty;
            return this;
        }

        ProductRequest build() {
            return new ProductRequest(
                "BL-TEST",
                "Test Product",
                null,
                interestRate,
                rateBasis,
                InterestMethod.FLAT,
                allowedFrequencies,
                new BigDecimal("1"),
                new BigDecimal("300000"),
                processingFeePercent,
                null,
                graceDays,
                overdueAfterDays,
                npaAfterDays,
                0,
                1,
                false,
                false,
                true,
                LocalDate.of(2026, 4, 1),
                false,
                true,
                0L,
                penalty,
                legacyRanges(),
                List.of()
            );
        }
    }
}

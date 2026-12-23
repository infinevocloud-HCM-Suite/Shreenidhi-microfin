package com.shreenidhi.microfin.core.products;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.products.domain.LoanProduct;
import com.shreenidhi.microfin.core.products.domain.LoanProductRange;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.core.products.domain.PenaltyRule;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only {@link ProductCatalog} implementation used by downstream modules. */
@Service
public class ProductCatalogImpl implements ProductCatalog {

    private final LoanProductRepository loanProductRepository;

    public ProductCatalogImpl(LoanProductRepository loanProductRepository) {
        this.loanProductRepository = loanProductRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public ProductTerms termsOf(Long productId) {
        return toTerms(loadProduct(productId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProductTerms> productsFor(LoanType loanType) {
        if (loanType == null) {
            return List.of();
        }
        return loanProductRepository.findByLoanTypeOrderByNameAsc(loanType).stream()
            .map(ProductCatalogImpl::toTerms)
            .toList();
    }

    private static ProductTerms toTerms(LoanProduct p) {
        return new ProductTerms(
            p.getId(),
            p.getLoanType(),
            p.getCode(),
            p.getName(),
            p.getInterestRate(),
            p.getRateBasis(),
            p.getInterestMethod(),
            p.getAllowedFrequencies().isEmpty()
                ? EnumSet.noneOf(RepaymentFrequency.class)
                : EnumSet.copyOf(p.getAllowedFrequencies()),
            p.getMinAmount(),
            p.getMaxAmount(),
            p.getProcessingFeePercent(),
            p.getFeeGstPercent(),
            p.getGraceDays(),
            p.getOverdueAfterDays(),
            p.getNpaAfterDays(),
            p.getBackdateLimitDays(),
            p.getMaxActiveLoansPerPerson(),
            p.isSkipSundays(),
            p.isSkipHolidays(),
            p.isAllowRateOverride(),
            p.isActive(),
            p.getForeclosureRebateCapPercent(),
            p.getEffectiveFrom()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<Integer> tenuresFor(Long productId, BigDecimal amount) {
        if (!ProductValidator.isWholeRupees(amount)) {
            throw new RuleViolationException("WHOLE_RUPEES", "Loan amount must be in whole rupees");
        }
        LoanProduct p = loadProduct(productId);
        return p.getRanges().stream()
            .filter(r -> amount.compareTo(r.getMinAmount()) >= 0 && amount.compareTo(r.getMaxAmount()) <= 0)
            .findFirst()
            .map(LoanProductRange::getTenuresMonths)
            .map(List::copyOf)
            .orElseThrow(() -> new RuleViolationException(
                "AMOUNT_OUT_OF_RANGE", "Amount " + amount + " is outside product " + p.getCode() + " ranges"));
    }

    @Override
    @Transactional(readOnly = true)
    public PenaltyRuleView penaltyRuleOf(Long productId) {
        LoanProduct p = loadProduct(productId);
        PenaltyRule r = p.getPenaltyRule();
        if (r == null) {
            throw new NotFoundException("PenaltyRule for product", productId);
        }
        return new PenaltyRuleView(
            r.getRuleType(),
            r.getAmount(),
            r.getGraceDays(),
            r.getCapAmount(),
            r.getCapPercentOfEmi(),
            r.isStopAtEndDate(),
            r.getSlabs().stream()
                .map(s -> new PenaltySlabView(s.getFromDay(), s.getToDay(), s.getAmountPerDay(), s.getFlatAmount()))
                .toList()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<DocumentRequirement> documentsFor(Long productId, String stageCode) {
        LoanProduct p = loadProduct(productId);
        return p.getDocuments().stream()
            .filter(d -> stageCode == null || stageCode.equals(d.getStageCode()))
            .map(d -> new DocumentRequirement(d.getStageCode(), d.getDocumentType(), d.getAppliesTo(), d.isMandatory()))
            .toList();
    }

    private LoanProduct loadProduct(Long productId) {
        return loanProductRepository.findById(productId)
            .orElseThrow(() -> new NotFoundException("LoanProduct", productId));
    }
}

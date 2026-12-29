package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.api.FeeAction;
import com.shreenidhi.microfin.business.applications.api.FeeActionRequest;
import com.shreenidhi.microfin.business.applications.api.FeeView;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.ProcessingFee;
import com.shreenidhi.microfin.business.applications.domain.ProcessingFeeRepository;
import com.shreenidhi.microfin.business.applications.domain.ProcessingFeeStatus;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.schedule.LoanPermissions;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Processing fee preview, payment recording, and waiver for business applications (spec §2 rules 1–4). */
@Service
@RequiredArgsConstructor
public class ProcessingFeeService {

    private static final String STAGE_FEE = "FEE";

    private final BusinessApplicationReadService applicationReadService;
    private final BusinessApplicationQueryService applicationQueryService;
    private final ProcessingFeeRepository feeRepository;
    private final ProductCatalog productCatalog;
    private final LookupService lookupService;
    private final StageEngine stageEngine;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public FeeView get(Long applicationId) {
        BusinessApplication app = applicationQueryService.loadInViewScope(applicationId);
        ProductTerms terms = productCatalog.termsOf(app.getProductId());
        BigDecimal sanctioned = effectiveAmount(app);
        ProcessingFee existing = feeRepository.findByApplicationId(applicationId).orElse(null);
        if (existing != null) {
            return toView(app, terms, sanctioned, existing);
        }
        var breakdown = ProcessingFeeCalculator.calculate(
            sanctioned, terms.processingFeePercent(), terms.feeGstPercent());
        return new FeeView(
            app.getId(),
            app.getVersion(),
            sanctioned,
            terms.processingFeePercent(),
            terms.processingFeePercent(),
            null,
            breakdown.feeAmount(),
            terms.feeGstPercent(),
            breakdown.gstAmount(),
            breakdown.totalDue(),
            terms.backdateLimitDays(),
            ProcessingFeeStatus.DUE,
            BigDecimal.ZERO.setScale(2),
            null,
            null,
            null,
            null,
            null,
            null,
            null
        );
    }

    @Transactional
    public FeeView act(Long applicationId, FeeActionRequest req) {
        CurrentUser user = CurrentUsers.require();
        BusinessApplication app = applicationReadService.lock(applicationId);
        assertScope(PipelinePermissions.PIPELINE_FEE_ACT, app);

        if (req == null || req.version() == null || req.action() == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("request", "VALIDATION_FAILED", "version and action are required")));
        }
        if (req.feePercent() != null
            && (req.feePercent().compareTo(BigDecimal.ZERO) < 0
                || req.feePercent().compareTo(new BigDecimal("100")) > 0)) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("feePercent", "OUT_OF_RANGE", "feePercent must be between 0 and 100")));
        }

        if (app.getStatus() != ApplicationStatus.IN_PROGRESS
            || !STAGE_FEE.equals(app.getCurrentStage())
            || (app.getStageStatus() != StageStatus.PENDING && app.getStageStatus() != StageStatus.SENT_BACK)) {
            throw new ConflictException(
                "INVALID_STAGE",
                "Processing fee can only be acted on at stage FEE when IN_PROGRESS");
        }
        if (!req.version().equals(app.getVersion())) {
            throw new ConflictException("STALE_VERSION", "Application has been modified; refresh and retry");
        }

        ProcessingFee existing = feeRepository.findByApplicationId(applicationId).orElse(null);
        if (existing != null && existing.getStatus() != ProcessingFeeStatus.DUE) {
            throw new ConflictException("FEE_ALREADY_SETTLED", "Processing fee has already been settled");
        }

        ProductTerms terms = productCatalog.termsOf(app.getProductId());
        BigDecimal sanctioned = effectiveAmount(app);
        BigDecimal rawPercent = req.feePercent() != null ? req.feePercent() : terms.processingFeePercent();
        BigDecimal effectivePercent = rawPercent.setScale(4, RoundingMode.HALF_UP);
        boolean overridden = effectivePercent.compareTo(terms.processingFeePercent().setScale(4, RoundingMode.HALF_UP)) != 0;
        if (overridden && !user.hasAction(LoanPermissions.LOAN_OVERRIDE_TERMS)) {
            throw new ForbiddenException("Missing permission " + LoanPermissions.LOAN_OVERRIDE_TERMS);
        }

        var breakdown = ProcessingFeeCalculator.calculate(sanctioned, effectivePercent, terms.feeGstPercent());
        ProcessingFee fee = existing != null ? existing : new ProcessingFee();
        fee.setApplicationId(applicationId);
        fee.setFeePercent(effectivePercent);
        fee.setFeePercentOverriddenBy(overridden ? user.userId() : null);
        fee.setFeeAmount(breakdown.feeAmount());
        fee.setGstPercent(terms.feeGstPercent());
        fee.setGstAmount(breakdown.gstAmount());

        String cleanedRemarks = normalizeOptionalRemarks(req.remarks());
        if (req.action() == FeeAction.WAIVE) {
            if (!user.hasAction(PipelinePermissions.PIPELINE_FEE_WAIVE)) {
                throw new ForbiddenException("Missing permission " + PipelinePermissions.PIPELINE_FEE_WAIVE);
            }
            assertScope(PipelinePermissions.PIPELINE_FEE_WAIVE, app);
            if (cleanedRemarks == null || cleanedRemarks.length() < 5) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("remarks", "REMARKS_REQUIRED", "Remarks (5-500 chars) required to waive")));
            }
            fee.setStatus(ProcessingFeeStatus.WAIVED);
            fee.setAmountPaid(Money.scale(BigDecimal.ZERO));
            fee.setPaidOn(null);
            fee.setPaymentMode(null);
            fee.setPaymentReference(null);
            fee.setCollectedBy(user.userId());
            fee.setRemarks(cleanedRemarks);
        } else {
            validatePay(req, breakdown.totalDue(), terms.backdateLimitDays(), fee, user.userId(), cleanedRemarks);
        }

        ProcessingFee saved = feeRepository.saveAndFlush(fee);
        stageEngine.complete(new StageRef(LoanType.BUSINESS, applicationId), STAGE_FEE, cleanedRemarks);

        auditLogService.record(new AuditEvent(
            "sn_business",
            "processing_fee",
            saved.getId(),
            existing == null ? AuditAction.INSERT : AuditAction.UPDATE,
            null,
            Map.of(
                "applicationId", applicationId,
                "status", saved.getStatus().name(),
                "feeAmount", saved.getFeeAmount(),
                "gstAmount", saved.getGstAmount(),
                "amountPaid", saved.getAmountPaid()
            ),
            null
        ));

        return toView(app, terms, sanctioned, saved);
    }

    private void validatePay(
        FeeActionRequest req,
        BigDecimal totalDue,
        int backdateLimitDays,
        ProcessingFee fee,
        Long userId,
        String cleanedRemarks
    ) {
        LocalDate today = AppTime.today(clock);
        if (req.paidOn() == null || req.paidOn().isAfter(today)) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("paidOn", "INVALID_DATE", "paidOn must be today or earlier")));
        }
        if (backdateLimitDays >= 0 && req.paidOn().isBefore(today.minusDays(backdateLimitDays))) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("paidOn", "BACKDATE_EXCEEDED", "paidOn exceeds backdate limit")));
        }
        String mode = req.paymentMode() == null ? "" : req.paymentMode().trim().toUpperCase(Locale.ROOT);
        if (mode.isEmpty() || !lookupService.exists("PAYMENT_MODE", mode)) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("paymentMode", "INVALID_PAYMENT_MODE", "Invalid payment mode")));
        }
        try {
            PaymentMode.valueOf(mode);
        } catch (IllegalArgumentException ex) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("paymentMode", "INVALID_PAYMENT_MODE", "Unsupported payment mode: " + mode)));
        }
        BigDecimal paid = req.amountPaid() == null ? null : Money.scale(req.amountPaid());
        if (paid == null || paid.compareTo(totalDue) != 0) {
            throw new RuleViolationException(
                "FEE_AMOUNT_MISMATCH",
                "amountPaid must equal total due " + totalDue);
        }
        fee.setStatus(ProcessingFeeStatus.PAID);
        fee.setAmountPaid(paid);
        fee.setPaidOn(req.paidOn());
        fee.setPaymentMode(mode);
        fee.setPaymentReference(req.paymentReference() == null ? null : req.paymentReference().trim());
        fee.setCollectedBy(userId);
        fee.setRemarks(cleanedRemarks);
    }

    private static BigDecimal effectiveAmount(BusinessApplication app) {
        return app.getSanctionedAmount() != null ? app.getSanctionedAmount() : app.getRequestedAmount();
    }

    private static String normalizeOptionalRemarks(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static void assertScope(String permissionCode, BusinessApplication app) {
        CurrentUser user = CurrentUsers.require();
        if (!user.hasAction(permissionCode)) {
            throw new ForbiddenException("Missing permission " + permissionCode);
        }
        ScopeFilter scope = DataScopes.filter(permissionCode);
        scope.assertBranch(app.getBranchId());
        if (scope.isOwn() && !app.getCreatedBy().equals(scope.userId())) {
            throw new ForbiddenException("Access denied outside own scope");
        }
    }

    private static FeeView toView(
        BusinessApplication app,
        ProductTerms terms,
        BigDecimal sanctioned,
        ProcessingFee fee
    ) {
        BigDecimal totalDue = Money.scale(fee.getFeeAmount().add(fee.getGstAmount()));
        return new FeeView(
            app.getId(),
            app.getVersion(),
            sanctioned,
            terms.processingFeePercent(),
            fee.getFeePercent(),
            fee.getFeePercentOverriddenBy(),
            fee.getFeeAmount(),
            fee.getGstPercent(),
            fee.getGstAmount(),
            totalDue,
            terms.backdateLimitDays(),
            fee.getStatus(),
            fee.getAmountPaid(),
            fee.getPaidOn(),
            fee.getPaymentMode(),
            fee.getPaymentReference(),
            fee.getCollectedBy(),
            fee.getRemarks(),
            fee.getChargeId(),
            fee.getReceiptId()
        );
    }
}

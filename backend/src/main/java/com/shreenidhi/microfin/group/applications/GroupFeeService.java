package com.shreenidhi.microfin.group.applications;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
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
import com.shreenidhi.microfin.group.applications.api.GroupFeeAction;
import com.shreenidhi.microfin.group.applications.api.GroupFeeActionRequest;
import com.shreenidhi.microfin.group.applications.api.GroupFeeView;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupFeeStatus;
import com.shreenidhi.microfin.group.applications.domain.GroupProcessingFee;
import com.shreenidhi.microfin.group.applications.domain.GroupProcessingFeeRepository;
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

/** Processing fee preview, payment recording, and waiver for group loan applications (spec T-44 rules 1–4). */
@Service
@RequiredArgsConstructor
public class GroupFeeService {

    private static final String STAGE_FEE = "FEE";
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private final GroupApplicationRepository applicationRepository;
    private final GroupApplicationQueryService queryService;
    private final GroupProcessingFeeRepository feeRepository;
    private final ProductCatalog productCatalog;
    private final LookupService lookupService;
    private final StageEngine stageEngine;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public GroupFeeView get(Long applicationId) {
        GroupApplication app = queryService.loadInViewScope(applicationId);
        ProductTerms terms = productCatalog.termsOf(app.getProductId());
        BigDecimal sanctioned = effectiveAmount(app);
        GroupProcessingFee existing = feeRepository.findByApplicationId(applicationId).orElse(null);
        if (existing != null) {
            return toView(app, terms, sanctioned, existing);
        }
        BigDecimal defaultPercent = scalePercent(terms.processingFeePercent());
        BigDecimal feeAmount = computeFee(sanctioned, defaultPercent);
        BigDecimal gstAmount = computeGst(feeAmount, terms.feeGstPercent());
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        BigDecimal totalDue = Money.scale(feeAmount.add(gstAmount));
        return new GroupFeeView(
            app.getId(),
            app.getVersion(),
            sanctioned,
            defaultPercent,
            defaultPercent,
            null,
            feeAmount,
            terms.feeGstPercent(),
            gstAmount,
            zero,
            totalDue,
            terms.backdateLimitDays(),
            GroupFeeStatus.DUE,
            zero,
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
    public GroupFeeView act(Long applicationId, GroupFeeActionRequest req) {
        CurrentUser user = CurrentUsers.require();
        GroupApplication app = applicationRepository.findByIdForUpdate(applicationId)
            .orElseThrow(() -> new NotFoundException("GroupApplication", applicationId));
        queryService.assertScope(user, PipelinePermissions.PIPELINE_FEE_ACT, app);
        if (req != null && req.action() == GroupFeeAction.WAIVE) {
            queryService.assertScope(user, PipelinePermissions.PIPELINE_FEE_WAIVE, app);
        }

        if (req == null || req.version() == null || req.action() == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("request", "VALIDATION_FAILED", "version and action are required")));
        }
        if (req.feePercent() != null
            && (req.feePercent().compareTo(BigDecimal.ZERO) < 0
                || req.feePercent().compareTo(ONE_HUNDRED) > 0)) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("feePercent", "OUT_OF_RANGE", "feePercent must be between 0 and 100")));
        }
        if (req.otherFeeAmount() != null && req.otherFeeAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("otherFeeAmount", "INVALID_AMOUNT", "otherFeeAmount cannot be negative")));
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

        GroupProcessingFee existing = feeRepository.findByApplicationId(applicationId).orElse(null);
        if (existing != null && existing.getStatus() != GroupFeeStatus.DUE) {
            throw new ConflictException("FEE_ALREADY_SETTLED", "Processing fee has already been settled");
        }

        ProductTerms terms = productCatalog.termsOf(app.getProductId());
        BigDecimal sanctioned = effectiveAmount(app);
        BigDecimal defaultPercent = scalePercent(terms.processingFeePercent());
        BigDecimal effectivePercent = scalePercent(
            req.feePercent() != null ? req.feePercent() : terms.processingFeePercent());
        boolean feeOverridden = effectivePercent.compareTo(defaultPercent) != 0;
        BigDecimal otherFee = req.otherFeeAmount() == null
            ? Money.scale(BigDecimal.ZERO)
            : Money.scale(req.otherFeeAmount());
        boolean otherFeeAdded = req.action() == GroupFeeAction.PAY && otherFee.compareTo(BigDecimal.ZERO) > 0;
        if ((feeOverridden || otherFeeAdded) && !user.hasAction(LoanPermissions.LOAN_OVERRIDE_TERMS)) {
            throw new ForbiddenException("Missing permission " + LoanPermissions.LOAN_OVERRIDE_TERMS);
        }

        BigDecimal feeAmount = computeFee(sanctioned, effectivePercent);
        BigDecimal gstAmount = computeGst(feeAmount, terms.feeGstPercent());

        GroupProcessingFee fee = existing != null ? existing : new GroupProcessingFee();
        fee.setApplicationId(applicationId);
        fee.setFeePercent(effectivePercent);
        fee.setFeePercentOverriddenBy(feeOverridden ? user.userId() : null);
        fee.setFeeAmount(feeAmount);
        fee.setGstPercent(terms.feeGstPercent());
        fee.setGstAmount(gstAmount);

        String cleanedRemarks = normalizeOptionalRemarks(req.remarks());
        if (req.action() == GroupFeeAction.WAIVE) {
            if (cleanedRemarks == null || cleanedRemarks.length() < 5) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("remarks", "REMARKS_REQUIRED", "Remarks (5-500 chars) required to waive")));
            }
            fee.setOtherFeeAmount(Money.scale(BigDecimal.ZERO));
            fee.setStatus(GroupFeeStatus.WAIVED);
            fee.setAmountPaid(Money.scale(BigDecimal.ZERO));
            fee.setPaidOn(null);
            fee.setPaymentMode(null);
            fee.setPaymentReference(null);
            fee.setCollectedBy(user.userId());
            fee.setRemarks(cleanedRemarks);
        } else {
            fee.setOtherFeeAmount(otherFee);
            BigDecimal totalDue = Money.scale(feeAmount.add(gstAmount).add(otherFee));
            validatePay(req, totalDue, terms.backdateLimitDays(), fee, user.userId(), cleanedRemarks);
        }

        GroupProcessingFee saved = feeRepository.saveAndFlush(fee);
        stageEngine.complete(new StageRef(LoanType.GROUP, applicationId), STAGE_FEE, cleanedRemarks);

        auditLogService.record(new AuditEvent(
            "sn_group",
            "processing_fee",
            saved.getId(),
            existing == null ? AuditAction.INSERT : AuditAction.UPDATE,
            null,
            Map.of(
                "applicationId", applicationId,
                "status", saved.getStatus().name(),
                "feeAmount", saved.getFeeAmount(),
                "gstAmount", saved.getGstAmount(),
                "otherFeeAmount", saved.getOtherFeeAmount(),
                "amountPaid", saved.getAmountPaid()
            ),
            null
        ));

        return toView(app, terms, sanctioned, saved);
    }

    private void validatePay(
        GroupFeeActionRequest req,
        BigDecimal totalDue,
        int backdateLimitDays,
        GroupProcessingFee fee,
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
        fee.setStatus(GroupFeeStatus.PAID);
        fee.setAmountPaid(paid);
        fee.setPaidOn(req.paidOn());
        fee.setPaymentMode(mode);
        fee.setPaymentReference(req.paymentReference() == null ? null : req.paymentReference().trim());
        fee.setCollectedBy(userId);
        fee.setRemarks(cleanedRemarks);
    }

    static BigDecimal computeFee(BigDecimal sanctioned, BigDecimal feePercent) {
        if (sanctioned == null || feePercent == null) {
            return Money.scale(BigDecimal.ZERO);
        }
        return sanctioned.multiply(feePercent).divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP);
    }

    static BigDecimal computeGst(BigDecimal feeAmount, BigDecimal gstPercent) {
        if (feeAmount == null || gstPercent == null || gstPercent.compareTo(BigDecimal.ZERO) <= 0) {
            return Money.scale(BigDecimal.ZERO);
        }
        return feeAmount.multiply(gstPercent).divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal scalePercent(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP) : value.setScale(4, RoundingMode.HALF_UP);
    }

    private static BigDecimal effectiveAmount(GroupApplication app) {
        return app.getSanctionedAmount() != null ? app.getSanctionedAmount() : app.getRequestedAmount();
    }

    private static String normalizeOptionalRemarks(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static GroupFeeView toView(
        GroupApplication app,
        ProductTerms terms,
        BigDecimal sanctioned,
        GroupProcessingFee fee
    ) {
        BigDecimal totalDue = Money.scale(
            fee.getFeeAmount().add(fee.getGstAmount()).add(fee.getOtherFeeAmount()));
        return new GroupFeeView(
            app.getId(),
            app.getVersion(),
            sanctioned,
            scalePercent(terms.processingFeePercent()),
            fee.getFeePercent(),
            fee.getFeePercentOverriddenBy(),
            fee.getFeeAmount(),
            terms.feeGstPercent(),
            fee.getGstAmount(),
            fee.getOtherFeeAmount(),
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


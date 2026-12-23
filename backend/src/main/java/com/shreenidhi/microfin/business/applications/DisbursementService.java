package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.agents.AgentAssignmentService;
import com.shreenidhi.microfin.business.applications.api.DisbursementRequest;
import com.shreenidhi.microfin.business.applications.api.DisbursementResponse;
import com.shreenidhi.microfin.business.applications.api.DisbursementView;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFile;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFileRepository;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.Disbursement;
import com.shreenidhi.microfin.business.applications.domain.DisbursementRepository;
import com.shreenidhi.microfin.business.applications.domain.Guarantor;
import com.shreenidhi.microfin.business.applications.domain.ProcessingFee;
import com.shreenidhi.microfin.business.applications.domain.ProcessingFeeRepository;
import com.shreenidhi.microfin.business.applications.domain.ProcessingFeeStatus;
import com.shreenidhi.microfin.business.customers.CustomerReadService;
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
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.settings.CalendarService;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.pipeline.api.StageView;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.journal.JournalEntryRequest;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.journal.PostingRules;
import com.shreenidhi.microfin.ledger.schedule.CalendarServiceCollectionCalendar;
import com.shreenidhi.microfin.ledger.schedule.LedgerEnums;
import com.shreenidhi.microfin.ledger.schedule.LoanPermissions;
import com.shreenidhi.microfin.ledger.schedule.ScheduleRequest;
import com.shreenidhi.microfin.ledger.schedule.ScheduleResult;
import com.shreenidhi.microfin.ledger.schedule.ScheduleService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Atomic business loan disbursement: creates {@code loan_account}, generates schedule, posts disbursement and
 * processing-fee ledger/journal entries, assigns collection agent, and completes {@code DISBURSEMENT} (spec §2 rules 7–9).
 */
@Service
@RequiredArgsConstructor
public class DisbursementService {

    private static final String STAGE_DISBURSEMENT = "DISBURSEMENT";

    private final BusinessApplicationReadService applicationReadService;
    private final BusinessApplicationQueryService applicationQueryService;
    private final DisbursementRepository disbursementRepository;
    private final ProcessingFeeRepository feeRepository;
    private final ApplicationFileRepository applicationFileRepository;
    private final CustomerReadService customerReadService;
    private final ProductCatalog productCatalog;
    private final LookupService lookupService;
    private final BranchRepository branchRepository;
    private final RegionRepository regionRepository;
    private final CalendarService calendarService;
    private final NumberGenerator numberGenerator;
    private final BusinessLoanAccountRepository loanAccountRepository;
    private final BusinessLoanChargeRepository loanChargeRepository;
    private final BusinessLoanReceiptRepository loanReceiptRepository;
    private final BusinessLoanAllocationRepository loanAllocationRepository;
    private final ScheduleService scheduleService;
    private final JournalService journalService;
    private final AgentAssignmentService agentAssignmentService;
    private final StageEngine stageEngine;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public DisbursementView get(Long applicationId) {
        BusinessApplication app = applicationQueryService.loadInViewScope(applicationId);
        ProductTerms terms = productCatalog.termsOf(app.getProductId());
        BigDecimal sanctioned = effectiveAmount(app);
        Disbursement existing = disbursementRepository.findByApplicationId(applicationId).orElse(null);
        if (existing != null) {
            String loanNumber = existing.getLoanId() == null
                ? null
                : loanAccountRepository.findById(existing.getLoanId()).map(BusinessLoanAccount::getLoanNumber).orElse(null);
            return new DisbursementView(
                app.getId(),
                app.getVersion(),
                sanctioned,
                terms.backdateLimitDays(),
                existing.getCollectionAgentUserId(),
                true,
                existing.getLoanId(),
                loanNumber,
                existing.getDisbursedAmount(),
                existing.getDisbursedOn(),
                existing.getMode(),
                existing.getReference(),
                existing.getRemarks(),
                existing.getProofFileId(),
                existing.getCollectionAgentUserId(),
                existing.getDisbursedBy()
            );
        }
        Long suggestedAgent = agentAssignmentService.suggestAgent(app.getCustomerId(), app.getBranchId()).orElse(null);
        return new DisbursementView(
            app.getId(),
            app.getVersion(),
            sanctioned,
            terms.backdateLimitDays(),
            suggestedAgent,
            false,
            null,
            null,
            sanctioned,
            AppTime.today(clock),
            null,
            null,
            null,
            null,
            suggestedAgent,
            null
        );
    }

    @Transactional
    public DisbursementResponse disburse(Long applicationId, DisbursementRequest req) {
        CurrentUser user = CurrentUsers.require();
        BusinessApplication app = applicationReadService.lock(applicationId);
        assertScope(PipelinePermissions.PIPELINE_DISBURSEMENT_ACT, app);

        if (req == null || req.version() == null || req.disbursedAmount() == null
            || req.disbursedAmount().compareTo(BigDecimal.ZERO) <= 0
            || req.disbursedOn() == null || req.mode() == null || req.mode().isBlank()
            || req.collectionAgentUserId() == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("request", "VALIDATION_FAILED", "Missing required disbursement fields")));
        }

        if ((app.getStatus() != ApplicationStatus.APPROVED && app.getStatus() != ApplicationStatus.IN_PROGRESS)
            || !STAGE_DISBURSEMENT.equals(app.getCurrentStage())
            || (app.getStageStatus() != StageStatus.PENDING && app.getStageStatus() != StageStatus.SENT_BACK)) {
            throw new ConflictException(
                "INVALID_STAGE",
                "Disbursement can only be performed at stage DISBURSEMENT");
        }
        if (!req.version().equals(app.getVersion())) {
            throw new ConflictException("STALE_VERSION", "Application has been modified; refresh and retry");
        }
        if (disbursementRepository.existsByApplicationId(applicationId)
            || loanAccountRepository.findByApplicationId(applicationId).isPresent()) {
            throw new ConflictException("ALREADY_DISBURSED", "Application has already been disbursed");
        }

        if (!customerReadService.canApply(app.getCustomerId())) {
            throw new RuleViolationException("CUSTOMER_NOT_ACTIVE", "Customer is not active");
        }
        List<Guarantor> guarantors = applicationReadService.activeGuarantors(applicationId);
        for (Guarantor g : guarantors) {
            if (customerReadService.isBlacklistedAadhaar(g.getAadhaarNumber())) {
                throw new RuleViolationException("GUARANTOR_BLACKLISTED", "Active guarantor is blacklisted");
            }
        }

        ProcessingFee fee = feeRepository.findByApplicationId(applicationId)
            .filter(f -> f.getStatus() == ProcessingFeeStatus.PAID || f.getStatus() == ProcessingFeeStatus.WAIVED)
            .orElseThrow(() -> new RuleViolationException(
                "PROCESSING_FEE_NOT_SETTLED", "Processing fee must be paid or waived before disbursement"));

        ProductTerms terms = productCatalog.termsOf(app.getProductId());
        BigDecimal sanctioned = effectiveAmount(app);
        BigDecimal disbursedAmount = Money.scale(req.disbursedAmount());
        if (disbursedAmount.compareTo(sanctioned) > 0) {
            throw new RuleViolationException(
                "DISBURSED_AMOUNT_EXCEEDS_SANCTIONED",
                "Disbursed amount cannot exceed sanctioned amount " + sanctioned);
        }
        if (disbursedAmount.compareTo(sanctioned) < 0 && !user.hasAction(LoanPermissions.LOAN_OVERRIDE_TERMS)) {
            throw new ForbiddenException("Missing permission " + LoanPermissions.LOAN_OVERRIDE_TERMS);
        }

        LocalDate today = AppTime.today(clock);
        if (req.disbursedOn().isAfter(today)) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("disbursedOn", "INVALID_DATE", "disbursedOn cannot be in the future")));
        }
        if (terms.backdateLimitDays() >= 0 && req.disbursedOn().isBefore(today.minusDays(terms.backdateLimitDays()))) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("disbursedOn", "BACKDATE_EXCEEDED", "disbursedOn exceeds backdate limit")));
        }

        String modeCode = req.mode().trim().toUpperCase(Locale.ROOT);
        if (!lookupService.exists("PAYMENT_MODE", modeCode)) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("mode", "INVALID_PAYMENT_MODE", "Invalid payment mode")));
        }
        PaymentMode paymentMode = PaymentMode.valueOf(modeCode);

        if (req.proofFileId() != null) {
            ApplicationFile proof = applicationFileRepository
                .findByIdAndApplicationId(req.proofFileId(), applicationId)
                .filter(f -> f.isActive() && f.getAppliesTo() == DocumentAppliesTo.DISBURSEMENT)
                .orElseThrow(() -> new RuleViolationException(
                    "DISBURSEMENT_PROOF_INVALID",
                    "proofFileId must be an active DISBURSEMENT file of this application"));
        }

        Branch branch = branchRepository.findById(app.getBranchId())
            .orElseThrow(() -> new NotFoundException("Branch", app.getBranchId()));
        Region region = regionRepository.findById(branch.getRegionId())
            .orElseThrow(() -> new NotFoundException("Region", branch.getRegionId()));

        String loanNumber = numberGenerator.next(NumberKind.LOAN, LoanType.BUSINESS, app.getBranchId(), req.disbursedOn());

        BusinessLoanAccount account = new BusinessLoanAccount();
        account.setApplicationId(applicationId);
        account.setLoanNumber(loanNumber);
        account.setBorrowerId(app.getCustomerId());
        account.setBranchId(app.getBranchId());
        account.setProductId(app.getProductId());
        account.setPrincipal(disbursedAmount);
        account.setInterestRate(app.getInterestRate());
        account.setRateBasis(LedgerEnums.of(app.getRateBasis()));
        account.setInterestMethod(LedgerEnums.of(app.getInterestMethod()));
        account.setTenureMonths(app.getTenureMonths());
        account.setRepaymentFrequency(LedgerEnums.of(app.getRepaymentFrequency()));
        account.setDisbursedOn(req.disbursedOn());
        account.setStartDate(req.disbursedOn());
        account.setEndDate(req.disbursedOn());
        account.setStatus(LoanStatus.ACTIVE);
        account.setStatusChangedAt(AppTime.now(clock));
        account.setCachedOutstanding(disbursedAmount);
        BusinessLoanAccount savedAccount = loanAccountRepository.saveAndFlush(account);

        ScheduleResult schedule = scheduleService.write(
            LoanType.BUSINESS,
            savedAccount.getId(),
            new ScheduleRequest(
                disbursedAmount,
                app.getInterestRate(),
                LedgerEnums.of(app.getRateBasis()),
                LedgerEnums.of(app.getInterestMethod()),
                app.getTenureMonths(),
                LedgerEnums.of(app.getRepaymentFrequency()),
                req.disbursedOn(),
                null,
                terms.skipSundays(),
                terms.skipHolidays(),
                new CalendarServiceCollectionCalendar(calendarService, region.getStateId())
            )
        );

        savedAccount.setTotalInterest(schedule.interest().totalInterest());
        savedAccount.setTotalReceivable(schedule.interest().totalReceivable());
        savedAccount.setInstalmentAmount(schedule.instalmentAmount());
        savedAccount.setInstalmentCount(schedule.instalmentCount());
        savedAccount.setStartDate(schedule.startDate());
        savedAccount.setEndDate(schedule.endDate());
        savedAccount.setCachedOutstanding(schedule.interest().totalReceivable());
        loanAccountRepository.saveAndFlush(savedAccount);

        journalService.post(
            LoanType.BUSINESS,
            new JournalEntryRequest(
                JournalEntryType.DISBURSEMENT,
                req.disbursedOn(),
                savedAccount.getId(),
                "sn_business.loan_account",
                savedAccount.getId(),
                "Loan disbursement " + loanNumber,
                "disb-" + applicationId,
                null,
                PostingRules.disbursementLines(disbursedAmount, schedule.interest().totalInterest(), paymentMode)
            )
        );

        postPaidFeeToLedger(app, savedAccount, fee, req.disbursedOn(), terms.backdateLimitDays());

        Disbursement disbursement = new Disbursement();
        disbursement.setApplicationId(applicationId);
        disbursement.setLoanId(savedAccount.getId());
        disbursement.setDisbursedAmount(disbursedAmount);
        disbursement.setDisbursedOn(req.disbursedOn());
        disbursement.setMode(modeCode);
        disbursement.setReference(req.reference() == null ? null : req.reference().trim());
        disbursement.setRemarks(req.remarks() == null ? null : req.remarks().trim());
        disbursement.setProofFileId(req.proofFileId());
        disbursement.setCollectionAgentUserId(req.collectionAgentUserId());
        disbursement.setDisbursedBy(user.userId());
        Disbursement savedDisbursement = disbursementRepository.saveAndFlush(disbursement);

        agentAssignmentService.assignAtDisbursement(
            savedAccount.getId(), req.collectionAgentUserId(), req.disbursedOn());

        StageView stageView = stageEngine.complete(
            new StageRef(LoanType.BUSINESS, applicationId),
            STAGE_DISBURSEMENT,
            req.remarks()
        );

        auditLogService.record(new AuditEvent(
            "sn_business",
            "disbursement",
            savedDisbursement.getId(),
            AuditAction.INSERT,
            null,
            Map.of(
                "applicationId", applicationId,
                "loanId", savedAccount.getId(),
                "loanNumber", loanNumber,
                "disbursedAmount", disbursedAmount,
                "collectionAgentUserId", req.collectionAgentUserId()
            ),
            null
        ));

        return new DisbursementResponse(
            applicationId,
            savedAccount.getId(),
            loanNumber,
            disbursedAmount,
            req.disbursedOn(),
            modeCode,
            req.collectionAgentUserId(),
            stageView.currentStage(),
            stageView.stageStatus().name(),
            stageView.status().name()
        );
    }

    private void postPaidFeeToLedger(
        BusinessApplication app,
        BusinessLoanAccount account,
        ProcessingFee fee,
        LocalDate disbursedOn,
        int backdateLimitDays
    ) {
        if (fee.getStatus() != ProcessingFeeStatus.PAID) {
            return;
        }
        BigDecimal totalFee = Money.scale(fee.getFeeAmount().add(fee.getGstAmount()));
        if (totalFee.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        LocalDate today = AppTime.today(clock);
        LocalDate receiptDate = fee.getPaidOn();
        if (receiptDate == null
            || (backdateLimitDays >= 0 && receiptDate.isBefore(today.minusDays(backdateLimitDays)))) {
            receiptDate = disbursedOn;
        }

        BusinessLoanCharge charge = new BusinessLoanCharge();
        charge.setLoanId(account.getId());
        charge.setChargeType(ChargeType.PROCESSING_FEE);
        charge.setAmount(totalFee);
        charge.setReason("Processing fee");
        charge.setChargedOn(receiptDate);
        BusinessLoanCharge savedCharge = loanChargeRepository.saveAndFlush(charge);

        journalService.post(
            LoanType.BUSINESS,
            new JournalEntryRequest(
                JournalEntryType.CHARGE,
                receiptDate,
                account.getId(),
                "sn_business.loan_charge",
                savedCharge.getId(),
                "Processing fee charge",
                "fee-chg-" + app.getId(),
                null,
                PostingRules.feeChargeLines(fee.getFeeAmount(), fee.getGstAmount())
            )
        );

        PaymentMode feeMode = PaymentMode.valueOf(fee.getPaymentMode());
        String receiptNumber = numberGenerator.next(
            NumberKind.RECEIPT, LoanType.BUSINESS, app.getBranchId(), receiptDate);

        BusinessLoanReceipt receipt = new BusinessLoanReceipt();
        receipt.setLoanId(account.getId());
        receipt.setReceiptNumber(receiptNumber);
        receipt.setRequestId("fee-" + app.getId() + "-" + UUID.randomUUID());
        receipt.setReceiptDate(receiptDate);
        receipt.setAmount(totalFee);
        receipt.setMode(feeMode);
        receipt.setReference(fee.getPaymentReference());
        receipt.setEmiOnly(false);
        receipt.setCollectedBy(fee.getCollectedBy());
        receipt.setRecordedBy(fee.getCollectedBy());
        receipt.setRecordedAt(AppTime.now(clock));
        receipt.setStatus(ReceiptStatus.POSTED);
        receipt.setOutstandingAfter(account.getCachedOutstanding());
        receipt.setInstalmentDueAfter(Money.scale(BigDecimal.ZERO));
        receipt.setChargesDueAfter(Money.scale(BigDecimal.ZERO));
        BusinessLoanReceipt savedReceipt = loanReceiptRepository.saveAndFlush(receipt);

        BusinessLoanAllocation allocation = new BusinessLoanAllocation();
        allocation.setReceiptId(savedReceipt.getId());
        allocation.setChargeId(savedCharge.getId());
        allocation.setAmount(totalFee);
        allocation.setKind(AllocationKind.FEE);
        loanAllocationRepository.saveAndFlush(allocation);

        journalService.post(
            LoanType.BUSINESS,
            new JournalEntryRequest(
                JournalEntryType.RECEIPT,
                receiptDate,
                account.getId(),
                "sn_business.loan_receipt",
                savedReceipt.getId(),
                "Processing fee receipt " + receiptNumber,
                savedReceipt.getRequestId(),
                null,
                PostingRules.feeReceiptLines(totalFee, feeMode, fee.getCollectedBy())
            )
        );

        fee.setChargeId(savedCharge.getId());
        fee.setReceiptId(savedReceipt.getId());
        feeRepository.saveAndFlush(fee);
    }

    private static BigDecimal effectiveAmount(BusinessApplication app) {
        return app.getSanctionedAmount() != null ? app.getSanctionedAmount() : app.getRequestedAmount();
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
}

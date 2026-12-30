package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.JournalEntryBase;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.handover.CashLimitGuard;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanCharge;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceipt;
import com.shreenidhi.microfin.ledger.journal.JournalEntryRequest;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.journal.PostingRules;
import com.shreenidhi.microfin.ledger.posting.PlannedAllocation.TargetKind;
import com.shreenidhi.microfin.ledger.posting.api.DuesResponse;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.schedule.ScheduleRequest;
import com.shreenidhi.microfin.ledger.schedule.ScheduleResult;
import com.shreenidhi.microfin.ledger.schedule.ScheduleService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Single write path for all collection receipts and balance updates across {@code sn_business} and {@code sn_group}
 * (CLAUDE.md rule 7, spec T-08).
 */
@Service
@RequiredArgsConstructor
public class PostingService {

    private static final Pattern REQUEST_ID_PATTERN = Pattern.compile("^[A-Za-z0-9-]{8,64}$");
    private static final Set<LoanStatus> OPEN_STATUSES =
        EnumSet.of(LoanStatus.ACTIVE, LoanStatus.OVERDUE, LoanStatus.NPA);

    private final LedgerRepositories ledgerRepositories;
    private final NumberGenerator numberGenerator;
    private final JournalService journalService;
    private final LookupService lookupService;
    private final ProductCatalog productCatalog;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final BorrowerNamePort borrowerNamePort;
    private final LoanOwnership loanOwnership;
    private final CashLimitGuard cashLimitGuard;
    private final ReferenceResolver referenceResolver;
    private final ScheduleService scheduleService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /** Records a customer receipt, allocates it to charges and instalments, posts the journal, and audits. */
    @Transactional
    public ReceiptResponse postReceipt(ReceiptCommand cmd, CurrentUser user) {
        Objects.requireNonNull(cmd, "command must not be null");
        Objects.requireNonNull(user, "user must not be null");
        if (cmd.requestId() == null || !REQUEST_ID_PATTERN.matcher(cmd.requestId()).matches()) {
            throw new PostingException("VALIDATION_FAILED", "requestId must be 8-64 alphanumeric or hyphen characters");
        }

        LoanType loanType = user.loanType();
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().lockById(cmd.loanId())
            .orElseThrow(() -> new NotFoundException("Loan", cmd.loanId()));

        LocalDate today = AppTime.today(clock);
        LocalDate effectiveScopeDate = cmd.receiptDate() != null ? cmd.receiptDate() : today;
        ScopeFilter scope = PostingSupport.resolveScope(user, CollectionPermissions.COLLECTION_RECORD);
        PostingSupport.assertLoanInScope(scope, loanType, loan, effectiveScopeDate, loanOwnership);

        if (!OPEN_STATUSES.contains(loan.getStatus())) {
            throw new ConflictException("LOAN_NOT_OPEN", "Loan " + loan.getLoanNumber() + " is " + loan.getStatus());
        }

        String normalizedRef = PostingSupport.normalizeReference(cmd.reference());
        Optional<? extends LoanReceiptBase> replayOpt =
            repos.receipts().findByLoanIdAndRequestId(loan.getId(), cmd.requestId());
        if (replayOpt.isPresent()) {
            return handleReplay(loanType, repos, loan, replayOpt.get(), cmd.amount(), cmd.mode(), normalizedRef);
        }

        BigDecimal scaledAmount = PostingSupport.validateAmount(cmd.amount());
        PaymentMode mode = validateModeAndReference(cmd.mode(), normalizedRef);

        LocalDate receiptDate = cmd.receiptDate() != null ? cmd.receiptDate() : today;
        validateReceiptDate(receiptDate, today, loan.getDisbursedOn());

        int backdatedDays = (int) ChronoUnit.DAYS.between(receiptDate, today);
        String backdateReason = null;
        if (backdatedDays > 0) {
            if (!user.hasAction(CollectionPermissions.COLLECTION_BACKDATE)) {
                throw new ForbiddenException("Missing permission: " + CollectionPermissions.COLLECTION_BACKDATE);
            }
            ProductTerms terms = productCatalog.termsOf(loan.getProductId());
            if (backdatedDays > terms.backdateLimitDays()) {
                throw new PostingException(
                    "RECEIPT_BACKDATED_TOO_FAR",
                    "Receipt back-dated by " + backdatedDays + " days exceeds product limit of "
                        + terms.backdateLimitDays() + " days");
            }
            String trimmedReason = cmd.reason() == null ? "" : cmd.reason().trim();
            if (trimmedReason.length() < 5 || trimmedReason.length() > 200) {
                throw new PostingException(
                    "BACKDATE_REASON_REQUIRED",
                    "A reason of 5 to 200 characters is required when back-dating a receipt");
            }
            backdateReason = trimmedReason;
        }

        Long collectedBy = cmd.collectedBy() != null ? cmd.collectedBy() : user.userId();
        if (!collectedBy.equals(user.userId())) {
            if (!user.hasAction(CollectionPermissions.COLLECTION_RECORD_FOR_OTHER)) {
                throw new ForbiddenException(
                    "Missing permission: " + CollectionPermissions.COLLECTION_RECORD_FOR_OTHER);
            }
            if (!staffReadService.isActiveInBranch(collectedBy, loan.getBranchId())) {
                throw new PostingException(
                    "COLLECTOR_INVALID",
                    "Selected collector is not active in the loan's branch");
            }
        }

        if (cmd.emiOnly() && !user.hasAction(CollectionPermissions.COLLECTION_EMI_ONLY)) {
            throw new ForbiddenException("Missing permission: " + CollectionPermissions.COLLECTION_EMI_ONLY);
        }

        cashLimitGuard.check(collectedBy, mode, scaledAmount);

        return executePost(
            loanType,
            repos,
            loan,
            cmd.requestId(),
            scaledAmount,
            mode,
            normalizedRef,
            cmd.emiOnly(),
            receiptDate,
            collectedBy,
            user.userId(),
            cmd.latitude(),
            cmd.longitude(),
            backdatedDays,
            backdateReason,
            null,
            false,
            null,
            null
        );
    }

    /** Records a foreclosure settlement receipt under the caller's loan lock and active transaction (T-12 rule 21). */
    @Transactional(propagation = Propagation.MANDATORY)
    public SettlementPosted postSettlement(
        LoanType loanType,
        LoanAccountBase lockedLoan,
        SettlementCommand cmd,
        Map<Long, BigDecimal> withheld,
        BigDecimal rebate,
        Long userId
    ) {
        return postSettlement(
            loanType,
            lockedLoan,
            cmd,
            withheld,
            rebate,
            AppTime.today(clock),
            userId,
            null
        );
    }

    /** Records a settlement receipt on an explicit date (used by migration replay, T-12 §8). */
    @Transactional(propagation = Propagation.MANDATORY)
    public SettlementPosted postSettlement(
        LoanType loanType,
        LoanAccountBase lockedLoan,
        SettlementCommand cmd,
        Map<Long, BigDecimal> withheld,
        BigDecimal rebate,
        LocalDate receiptDate,
        Long userId,
        String migratedFrom
    ) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(lockedLoan, "lockedLoan must not be null");
        Objects.requireNonNull(cmd, "command must not be null");
        Objects.requireNonNull(withheld, "withheld must not be null");
        Objects.requireNonNull(rebate, "rebate must not be null");
        Objects.requireNonNull(receiptDate, "receiptDate must not be null");
        Objects.requireNonNull(userId, "userId must not be null");

        if (cmd.requestId() == null || !REQUEST_ID_PATTERN.matcher(cmd.requestId()).matches()) {
            throw new PostingException("VALIDATION_FAILED", "requestId must be 8-64 alphanumeric or hyphen characters");
        }
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        String normalizedRef = PostingSupport.normalizeReference(cmd.reference());
        Optional<? extends LoanReceiptBase> replayOpt =
            repos.receipts().findByLoanIdAndRequestId(lockedLoan.getId(), cmd.requestId());
        if (replayOpt.isPresent()) {
            ReceiptResponse replayed = handleReplay(
                loanType, repos, lockedLoan, replayOpt.get(), cmd.amount(), cmd.mode(), normalizedRef);
            return new SettlementPosted(replayed, replayed.journalEntryId());
        }

        BigDecimal scaledAmount = PostingSupport.validateAmount(cmd.amount());
        PaymentMode mode = validateModeAndReference(cmd.mode(), normalizedRef);
        validateReceiptDate(receiptDate, AppTime.today(clock), lockedLoan.getDisbursedOn());

        ReceiptResponse response = executePost(
            loanType,
            repos,
            lockedLoan,
            cmd.requestId(),
            scaledAmount,
            mode,
            normalizedRef,
            false,
            receiptDate,
            userId,
            userId,
            null,
            null,
            0,
            null,
            migratedFrom,
            true,
            withheld,
            Money.scale(rebate)
        );
        return new SettlementPosted(response, response.journalEntryId());
    }

    /**
     * Initializes a disbursed loan account, writes its repayment schedule, posts the disbursement journal, and
     * atomically charges/settles any paid processing fee under the caller's active transaction (T-35 rule 9).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public DisbursementPosted postDisbursement(DisbursementCommand cmd) {
        Objects.requireNonNull(cmd, "command must not be null");
        Objects.requireNonNull(cmd.loanType(), "loanType must not be null");
        Objects.requireNonNull(cmd.applicationId(), "applicationId must not be null");
        Objects.requireNonNull(cmd.borrowerId(), "borrowerId must not be null");
        Objects.requireNonNull(cmd.branchId(), "branchId must not be null");
        Objects.requireNonNull(cmd.productId(), "productId must not be null");
        Objects.requireNonNull(cmd.disbursedOn(), "disbursedOn must not be null");
        Objects.requireNonNull(cmd.disbursementMode(), "disbursementMode must not be null");

        BigDecimal principal = PostingSupport.validateAmount(cmd.principal());
        LedgerRepositorySet repos = ledgerRepositories.forType(cmd.loanType());
        String loanNumber = numberGenerator.next(
            NumberKind.LOAN, cmd.loanType(), cmd.branchId(), cmd.disbursedOn());

        LoanAccountBase account = newLoanAccount(cmd.loanType());
        account.setApplicationId(cmd.applicationId());
        account.setLoanNumber(loanNumber);
        account.setBorrowerId(cmd.borrowerId());
        account.setBranchId(cmd.branchId());
        account.setProductId(cmd.productId());
        account.setPrincipal(principal);
        account.setInterestRate(cmd.interestRate());
        account.setRateBasis(cmd.rateBasis());
        account.setInterestMethod(cmd.interestMethod());
        account.setTenureMonths(cmd.tenureMonths());
        account.setRepaymentFrequency(cmd.repaymentFrequency());
        account.setDisbursedOn(cmd.disbursedOn());
        account.setStartDate(cmd.disbursedOn());
        account.setEndDate(cmd.disbursedOn());
        account.setStatus(LoanStatus.ACTIVE);
        account.setStatusChangedAt(AppTime.now(clock));
        account.setCachedOutstanding(principal);
        LoanAccountBase savedAccount = saveAccountAndFlush(repos, account);

        ScheduleResult schedule = scheduleService.write(
            cmd.loanType(),
            savedAccount.getId(),
            new ScheduleRequest(
                principal,
                cmd.interestRate(),
                cmd.rateBasis(),
                cmd.interestMethod(),
                cmd.tenureMonths(),
                cmd.repaymentFrequency(),
                cmd.disbursedOn(),
                cmd.firstDueDate(),
                cmd.skipSundays(),
                cmd.skipHolidays(),
                cmd.collectionCalendar()
            )
        );

        savedAccount.setTotalInterest(schedule.interest().totalInterest());
        savedAccount.setTotalReceivable(schedule.interest().totalReceivable());
        savedAccount.setInstalmentAmount(schedule.instalmentAmount());
        savedAccount.setInstalmentCount(schedule.instalmentCount());
        savedAccount.setStartDate(schedule.startDate());
        savedAccount.setEndDate(schedule.endDate());
        savedAccount.setCachedOutstanding(schedule.interest().totalReceivable());
        savedAccount = saveAccountAndFlush(repos, savedAccount);

        String schemaPrefix = schemaName(cmd.loanType());
        journalService.post(
            cmd.loanType(),
            new JournalEntryRequest(
                JournalEntryType.DISBURSEMENT,
                cmd.disbursedOn(),
                savedAccount.getId(),
                schemaPrefix + ".loan_account",
                savedAccount.getId(),
                "Loan disbursement " + loanNumber,
                "disb-" + cmd.applicationId(),
                null,
                PostingRules.disbursementLines(principal, schedule.interest().totalInterest(), cmd.disbursementMode())
            )
        );

        Long feeChargeId = null;
        Long feeReceiptId = null;
        if (cmd.fee() != null) {
            long[] feeLinks = postDisbursementFee(cmd.loanType(), repos, savedAccount, cmd.applicationId(), cmd.fee());
            if (feeLinks != null) {
                feeChargeId = feeLinks[0];
                feeReceiptId = feeLinks[1];
            }
        }

        return new DisbursementPosted(
            savedAccount.getId(),
            loanNumber,
            schedule.interest().totalInterest(),
            schedule.interest().totalReceivable(),
            feeChargeId,
            feeReceiptId
        );
    }

    private long[] postDisbursementFee(
        LoanType loanType,
        LedgerRepositorySet repos,
        LoanAccountBase loan,
        Long applicationId,
        DisbursementCommand.FeePosting fee
    ) {
        BigDecimal feeAmt = fee.feeAmount() == null ? BigDecimal.ZERO : Money.scale(fee.feeAmount());
        BigDecimal gstAmt = fee.gstAmount() == null ? BigDecimal.ZERO : Money.scale(fee.gstAmount());
        BigDecimal otherAmt = fee.otherFeeAmount() == null ? BigDecimal.ZERO : Money.scale(fee.otherFeeAmount());
        BigDecimal incomeAmt = Money.scale(feeAmt.add(otherAmt));
        BigDecimal totalFee = Money.scale(incomeAmt.add(gstAmt));
        if (totalFee.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }

        LocalDate receiptDate = Objects.requireNonNull(fee.receiptDate(), "fee receiptDate must not be null");
        LocalDate today = AppTime.today(clock);
        if (receiptDate.isAfter(today)) {
            throw new PostingException("DATE_IN_FUTURE", "Fee receipt date cannot be in the future");
        }

        String normalizedRef = PostingSupport.normalizeReference(fee.paymentReference());
        PaymentMode feeMode = validateFeeModeAndReference(fee.paymentMode(), normalizedRef);
        // No cash-limit check here: the cash moved at the FEE stage on receiptDate, possibly days earlier and
        // into another user's hands; disbursement must not fail on the fee collector's balance today (T-35 §14 A1).

        String schemaPrefix = schemaName(loanType);
        LoanChargeBase charge = newCharge(loanType);
        charge.setLoanId(loan.getId());
        charge.setChargeType(ChargeType.PROCESSING_FEE);
        charge.setAmount(totalFee);
        charge.setReason("Processing fee");
        charge.setChargedOn(receiptDate);
        LoanChargeBase savedCharge = saveChargeAndFlush(repos, charge);

        journalService.post(
            loanType,
            new JournalEntryRequest(
                JournalEntryType.CHARGE,
                receiptDate,
                loan.getId(),
                schemaPrefix + ".loan_charge",
                savedCharge.getId(),
                "Processing fee charge",
                "fee-chg-" + applicationId,
                null,
                PostingRules.feeChargeLines(incomeAmt, gstAmt)
            )
        );

        List<? extends LoanInstallmentBase> openInstallments = repos.installments()
            .findByLoanIdAndStatusNotOrderBySeqNo(loan.getId(), InstallmentStatus.PAID);
        List<ChargeBalance> openCharges = PostingSupport.loadOpenCharges(repos, loan.getId());
        Dues duesBefore = DuesCalculator.compute(openInstallments, openCharges, receiptDate);
        AllocationPlan plan = new AllocationPlan(
            List.of(new PlannedAllocation(TargetKind.CHARGE, savedCharge.getId(), AllocationKind.FEE, totalFee)),
            BigDecimal.ZERO,
            totalFee,
            BigDecimal.ZERO,
            BigDecimal.ZERO
        );
        Dues duesAfter = DuesCalculator.projectAfter(duesBefore, plan, receiptDate);
        BigDecimal snapshotOutstanding = duesAfter.maxCollectible();
        BigDecimal snapshotInstalmentDue = duesAfter.instalmentDue();
        BigDecimal snapshotChargesDue = duesAfter.chargesDue();

        String resolvedRef = referenceResolver.resolve(repos, feeMode, normalizedRef);
        String receiptNumber = numberGenerator.next(
            NumberKind.RECEIPT, loanType, loan.getBranchId(), receiptDate);

        LoanReceiptBase receipt = newReceipt(loanType);
        receipt.setLoanId(loan.getId());
        receipt.setReceiptNumber(receiptNumber);
        receipt.setRequestId("fee-" + applicationId + "-" + UUID.randomUUID());
        receipt.setReceiptDate(receiptDate);
        receipt.setAmount(totalFee);
        receipt.setMode(feeMode);
        receipt.setReference(resolvedRef);
        receipt.setEmiOnly(false);
        receipt.setCollectedBy(fee.collectedBy());
        receipt.setRecordedBy(fee.recordedBy());
        receipt.setRecordedAt(AppTime.now(clock));
        receipt.setStatus(ReceiptStatus.POSTED);
        receipt.setOutstandingAfter(snapshotOutstanding);
        receipt.setInstalmentDueAfter(snapshotInstalmentDue);
        receipt.setChargesDueAfter(snapshotChargesDue);
        LoanReceiptBase savedReceipt = saveReceipt(repos, receipt);

        LoanAllocationBase allocation = newAllocation(loanType);
        allocation.setReceiptId(savedReceipt.getId());
        allocation.setChargeId(savedCharge.getId());
        allocation.setAmount(totalFee);
        allocation.setKind(AllocationKind.FEE);
        saveAllocations(repos, List.of(allocation));

        journalService.post(
            loanType,
            new JournalEntryRequest(
                JournalEntryType.RECEIPT,
                receiptDate,
                loan.getId(),
                schemaPrefix + ".loan_receipt",
                savedReceipt.getId(),
                "Processing fee receipt " + receiptNumber,
                savedReceipt.getRequestId(),
                null,
                PostingRules.feeReceiptLines(totalFee, feeMode, fee.collectedBy())
            )
        );

        loan.setCachedOutstanding(snapshotOutstanding);
        saveAccount(repos, loan);

        eventPublisher.publishEvent(new ReceiptPosted(
            loanType,
            loan.getId(),
            savedReceipt.getId(),
            savedReceipt.getReceiptNumber(),
            savedReceipt.getReceiptDate(),
            savedReceipt.getAmount(),
            savedReceipt.getMode(),
            BigDecimal.ZERO,
            totalFee,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            snapshotOutstanding,
            fee.collectedBy(),
            fee.recordedBy(),
            0,
            null,
            false
        ));

        return new long[]{savedCharge.getId(), savedReceipt.getId()};
    }

    private PaymentMode validateFeeModeAndReference(String rawMode, String normalizedRef) {
        if (rawMode == null || rawMode.isBlank()) {
            throw new PostingException("MODE_INVALID", "Payment mode is required");
        }
        String code = rawMode.trim().toUpperCase(Locale.ROOT);
        if (!lookupService.exists("PAYMENT_MODE", code)) {
            throw new PostingException("MODE_INVALID", "Unsupported or inactive payment mode: " + code);
        }
        PaymentMode mode;
        try {
            mode = PaymentMode.valueOf(code);
        } catch (IllegalArgumentException ex) {
            throw new PostingException("MODE_INVALID", "Unsupported payment mode: " + code);
        }
        if (normalizedRef != null && normalizedRef.length() > 50) {
            throw new PostingException("VALIDATION_FAILED", "Reference cannot exceed 50 characters");
        }
        return mode;
    }

    /** Replays a historical legacy receipt during migration without scope, back-date, or collector-permission checks. */
    @Transactional
    public ReceiptResponse replay(LoanType loanType, MigrationReceiptCommand cmd) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(cmd, "command must not be null");
        if (cmd.requestId() == null || !REQUEST_ID_PATTERN.matcher(cmd.requestId()).matches()) {
            throw new PostingException("VALIDATION_FAILED", "requestId must be 8-64 alphanumeric or hyphen characters");
        }
        if (cmd.collectedBy() == null) {
            throw new PostingException("COLLECTOR_INVALID", "collectedBy is required for migration replay");
        }
        if (cmd.receiptDate() == null) {
            throw new PostingException("VALIDATION_FAILED", "receiptDate is required for migration replay");
        }

        boolean setActor = false;
        if (JobActor.get().isEmpty()) {
            JobActor.set(SystemUser.ID);
            setActor = true;
        }
        try {
            LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
            LoanAccountBase loan = repos.accounts().lockById(cmd.loanId())
                .orElseThrow(() -> new NotFoundException("Loan", cmd.loanId()));

            if (!OPEN_STATUSES.contains(loan.getStatus())) {
                throw new ConflictException("LOAN_NOT_OPEN", "Loan " + loan.getLoanNumber() + " is " + loan.getStatus());
            }

            String normalizedRef = PostingSupport.normalizeReference(cmd.reference());
            Optional<? extends LoanReceiptBase> replayOpt =
                repos.receipts().findByLoanIdAndRequestId(loan.getId(), cmd.requestId());
            if (replayOpt.isPresent()) {
                return handleReplay(loanType, repos, loan, replayOpt.get(), cmd.amount(), cmd.mode(), normalizedRef);
            }

            BigDecimal scaledAmount = PostingSupport.validateAmount(cmd.amount());
            PaymentMode mode = validateModeAndReference(cmd.mode(), normalizedRef);
            LocalDate today = AppTime.today(clock);
            validateReceiptDate(cmd.receiptDate(), today, loan.getDisbursedOn());

            return executePost(
                loanType,
                repos,
                loan,
                cmd.requestId(),
                scaledAmount,
                mode,
                normalizedRef,
                cmd.emiOnly(),
                cmd.receiptDate(),
                cmd.collectedBy(),
                SystemUser.ID,
                cmd.latitude(),
                cmd.longitude(),
                0,
                null,
                cmd.migratedFrom(),
                false,
                null,
                null
            );
        } finally {
            if (setActor) {
                JobActor.clear();
            }
        }
    }

    /** Computes current loan dues and optional allocation plan preview as of {@code asOf}. */
    @Transactional(readOnly = true)
    public DuesResponse dues(LoanType loanType, Long loanId, LocalDate asOf, BigDecimal amount, boolean emiOnly) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().findById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));

        LocalDate today = AppTime.today(clock);
        LocalDate effectiveDate = asOf != null ? asOf : today;
        if (effectiveDate.isAfter(today)) {
            throw new PostingException("DATE_IN_FUTURE", "asOf date cannot be in the future");
        }

        Dues dues = PostingSupport.computeCurrentDues(repos, loanId, effectiveDate);
        AllocationPlan plan = null;
        if (amount != null) {
            BigDecimal scaledAmount = PostingSupport.validateAmount(amount);
            checkCaps(dues, scaledAmount, emiOnly);
            plan = DuesCalculator.plan(dues, scaledAmount, emiOnly);
        }

        return new DuesResponse(
            loan.getId(),
            loan.getLoanNumber(),
            effectiveDate,
            dues.instalmentDue(),
            dues.instalmentOutstanding(),
            dues.chargesDue(),
            dues.totalDue(),
            dues.maxCollectible(),
            dues.instalmentOutstanding(),
            PostingSupport.resolveNextDueDate(dues.instalments(), effectiveDate),
            PostingSupport.countOverdueInstalments(dues.instalments(), effectiveDate),
            plan
        );
    }

    private ReceiptResponse handleReplay(
        LoanType loanType,
        LedgerRepositorySet repos,
        LoanAccountBase loan,
        LoanReceiptBase existing,
        BigDecimal reqAmount,
        String reqMode,
        String normalizedRef
    ) {
        boolean sameAmount = reqAmount != null
            && reqAmount.stripTrailingZeros().scale() <= Money.SCALE
            && reqAmount.compareTo(existing.getAmount()) == 0;
        boolean sameMode = reqMode != null && reqMode.trim().equalsIgnoreCase(existing.getMode().name());
        boolean sameRef = Objects.equals(normalizedRef, existing.getReference())
            || ReferenceResolver.matchesBaseOrSuffix(existing.getReference(), normalizedRef);
        if (!sameAmount || !sameMode || !sameRef) {
            throw new ConflictException(
                "REQUEST_ID_REUSED",
                "requestId already used for a different receipt payload");
        }
        List<? extends LoanAllocationBase> allocations = repos.allocations().findByReceiptId(existing.getId());
        return PostingSupport.buildReceiptResponse(
            loanType,
            repos,
            loan,
            existing,
            allocations,
            null,
            true,
            null,
            staffReadService,
            branchReadService,
            borrowerNamePort,
            lookupService
        );
    }

    private ReceiptResponse executePost(
        LoanType loanType,
        LedgerRepositorySet repos,
        LoanAccountBase loan,
        String requestId,
        BigDecimal scaledAmount,
        PaymentMode mode,
        String normalizedRef,
        boolean emiOnly,
        LocalDate receiptDate,
        Long collectedBy,
        Long recordedBy,
        BigDecimal latitude,
        BigDecimal longitude,
        int backdatedDays,
        String backdateReason,
        String migratedFrom,
        boolean settlement,
        Map<Long, BigDecimal> withheld,
        BigDecimal rebate
    ) {
        List<? extends LoanInstallmentBase> openInstallments = repos.installments()
            .findByLoanIdAndStatusNotOrderBySeqNo(loan.getId(), InstallmentStatus.PAID);
        List<ChargeBalance> openCharges = PostingSupport.loadOpenCharges(repos, loan.getId());
        Dues duesBefore = DuesCalculator.compute(openInstallments, openCharges, receiptDate);

        AllocationPlan plan;
        if (settlement) {
            plan = DuesCalculator.planSettlement(duesBefore, scaledAmount, withheld);
        } else {
            checkCaps(duesBefore, scaledAmount, emiOnly);
            plan = DuesCalculator.plan(duesBefore, scaledAmount, emiOnly);
        }
        BigDecimal rowSum = plan.allocations().stream()
            .map(PlannedAllocation::amount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (plan.total().compareTo(scaledAmount) != 0 || rowSum.compareTo(scaledAmount) != 0) {
            throw new IllegalStateException(
                "Allocation sum " + plan.total() + " / rows " + rowSum
                    + " does not equal receipt amount " + scaledAmount);
        }

        Dues duesAfter = DuesCalculator.projectAfter(duesBefore, plan, receiptDate);
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        if (settlement) {
            if (duesAfter.chargesDue().compareTo(zero) != 0) {
                throw new IllegalStateException("Settlement did not clear all charges: " + duesAfter.chargesDue());
            }
            for (InstalmentBalance inst : duesAfter.instalments()) {
                BigDecimal expectedWithheld = Money.scale(withheld.getOrDefault(inst.installmentId(), zero));
                if (inst.balance().compareTo(expectedWithheld) != 0) {
                    throw new IllegalStateException(
                        "Post-settlement instalment " + inst.installmentId() + " balance " + inst.balance()
                            + " does not match withheld " + expectedWithheld);
                }
            }
            if (duesAfter.instalmentOutstanding().compareTo(Money.scale(rebate)) != 0) {
                throw new IllegalStateException(
                    "Post-settlement remaining instalment balance " + duesAfter.instalmentOutstanding()
                        + " does not match rebate " + rebate);
            }
        }
        String resolvedRef = referenceResolver.resolve(repos, mode, normalizedRef);
        String receiptNumber = numberGenerator.next(NumberKind.RECEIPT, loanType, loan.getBranchId(), receiptDate);

        LoanReceiptBase receipt = newReceipt(loanType);
        receipt.setLoanId(loan.getId());
        receipt.setReceiptNumber(receiptNumber);
        receipt.setRequestId(requestId);
        receipt.setReceiptDate(receiptDate);
        receipt.setAmount(scaledAmount);
        receipt.setMode(mode);
        receipt.setReference(resolvedRef);
        receipt.setEmiOnly(emiOnly);
        receipt.setCollectedBy(collectedBy);
        receipt.setRecordedBy(recordedBy);
        receipt.setRecordedAt(AppTime.now(clock));
        receipt.setStatus(ReceiptStatus.POSTED);
        receipt.setLatitude(latitude);
        receipt.setLongitude(longitude);
        receipt.setMigratedFrom(migratedFrom);
        BigDecimal snapshotOutstanding = settlement ? zero : duesAfter.maxCollectible();
        BigDecimal snapshotInstalmentDue = settlement ? zero : duesAfter.instalmentDue();
        BigDecimal snapshotChargesDue = settlement ? zero : duesAfter.chargesDue();
        receipt.setOutstandingAfter(snapshotOutstanding);
        receipt.setInstalmentDueAfter(snapshotInstalmentDue);
        receipt.setChargesDueAfter(snapshotChargesDue);

        LoanReceiptBase savedReceipt = saveReceipt(repos, receipt);

        List<LoanAllocationBase> allocationEntities = new ArrayList<>(plan.allocations().size());
        Map<Long, BigDecimal> instAdded = new HashMap<>();

        for (PlannedAllocation planned : plan.allocations()) {
            LoanAllocationBase alloc = newAllocation(loanType);
            alloc.setReceiptId(savedReceipt.getId());
            alloc.setKind(planned.kind());
            alloc.setAmount(planned.amount());
            if (planned.targetKind() == TargetKind.CHARGE) {
                alloc.setChargeId(planned.targetId());
            } else {
                alloc.setInstallmentId(planned.targetId());
                instAdded.merge(planned.targetId(), planned.amount(), BigDecimal::add);
            }
            allocationEntities.add(alloc);
        }
        List<LoanAllocationBase> savedAllocations = saveAllocations(repos, allocationEntities);

        List<LoanInstallmentBase> touchedInstallments = new ArrayList<>();
        for (LoanInstallmentBase inst : openInstallments) {
            BigDecimal added = instAdded.get(inst.getId());
            if (added != null && added.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal updatedPaid = Money.scale(inst.getPaidAmount().add(added));
                inst.setPaidAmount(updatedPaid);
                if (updatedPaid.compareTo(Money.scale(inst.getAmountDue())) == 0) {
                    inst.setStatus(InstallmentStatus.PAID);
                    inst.setPaidOn(receiptDate);
                } else if (inst.getStatus() != InstallmentStatus.OVERDUE) {
                    inst.setStatus(InstallmentStatus.PARTLY_PAID);
                }
                touchedInstallments.add(inst);
            }
        }
        if (!touchedInstallments.isEmpty()) {
            saveInstallments(repos, touchedInstallments);
        }

        JournalEntryBase journalEntry = journalService.postReceipt(loanType, savedReceipt, plan, collectedBy);

        loan.setCachedOutstanding(snapshotOutstanding);
        saveAccount(repos, loan);

        eventPublisher.publishEvent(new ReceiptPosted(
            loanType,
            loan.getId(),
            savedReceipt.getId(),
            savedReceipt.getReceiptNumber(),
            savedReceipt.getReceiptDate(),
            savedReceipt.getAmount(),
            savedReceipt.getMode(),
            plan.penaltyApplied(),
            plan.feeApplied(),
            plan.interestApplied(),
            plan.principalApplied(),
            snapshotOutstanding,
            collectedBy,
            recordedBy,
            backdatedDays,
            backdateReason,
            settlement
        ));

        return PostingSupport.buildReceiptResponse(
            loanType,
            repos,
            loan,
            savedReceipt,
            savedAllocations,
            journalEntry.getId(),
            false,
            null,
            staffReadService,
            branchReadService,
            borrowerNamePort,
            lookupService
        );
    }

    private PaymentMode validateModeAndReference(String rawMode, String normalizedRef) {
        if (rawMode == null || rawMode.isBlank()) {
            throw new PostingException("MODE_INVALID", "Payment mode is required");
        }
        String code = rawMode.trim().toUpperCase(Locale.ROOT);
        if (!lookupService.exists("PAYMENT_MODE", code)) {
            throw new PostingException("MODE_INVALID", "Unsupported or inactive payment mode: " + code);
        }
        PaymentMode mode;
        try {
            mode = PaymentMode.valueOf(code);
        } catch (IllegalArgumentException ex) {
            throw new PostingException("MODE_INVALID", "Unsupported payment mode: " + code);
        }
        if (normalizedRef != null && normalizedRef.length() > 50) {
            throw new PostingException("VALIDATION_FAILED", "Reference cannot exceed 50 characters");
        }
        if (mode != PaymentMode.CASH && normalizedRef == null) {
            throw new PostingException("REFERENCE_REQUIRED", "Reference is required for " + mode.name() + " receipts");
        }
        return mode;
    }

    private static void validateReceiptDate(LocalDate receiptDate, LocalDate today, LocalDate disbursedOn) {
        if (receiptDate.isAfter(today)) {
            throw new PostingException("DATE_IN_FUTURE", "Receipt date cannot be in the future");
        }
        if (receiptDate.isBefore(disbursedOn)) {
            throw new PostingException(
                "DATE_BEFORE_DISBURSEMENT",
                "Receipt date " + receiptDate + " cannot be before disbursement date " + disbursedOn);
        }
    }

    private static void checkCaps(Dues dues, BigDecimal amount, boolean emiOnly) {
        if (emiOnly) {
            if (dues.instalmentOutstanding().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ConflictException("EMI_ONLY_NOTHING_DUE", "No unpaid instalments remain on this loan");
            }
            if (amount.compareTo(dues.instalmentOutstanding()) > 0) {
                throw new PostingException(
                    "EMI_ONLY_EXCEEDS_DUE",
                    "Amount exceeds EMI outstanding cap of " + dues.instalmentOutstanding());
            }
        } else {
            if (dues.maxCollectible().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ConflictException("NOTHING_DUE", "No dues remain on this loan");
            }
            if (amount.compareTo(dues.maxCollectible()) > 0) {
                throw new PostingException(
                    "AMOUNT_EXCEEDS_DUE",
                    "Amount exceeds max collectible cap of " + dues.maxCollectible());
            }
        }
    }

    private static LoanAccountBase newLoanAccount(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> new BusinessLoanAccount();
            case GROUP -> new GroupLoanAccount();
        };
    }

    private static LoanChargeBase newCharge(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> new BusinessLoanCharge();
            case GROUP -> new GroupLoanCharge();
        };
    }

    private static String schemaName(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> "sn_business";
            case GROUP -> "sn_group";
        };
    }

    private static LoanReceiptBase newReceipt(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> new BusinessLoanReceipt();
            case GROUP -> new GroupLoanReceipt();
        };
    }

    private static LoanAllocationBase newAllocation(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> new BusinessLoanAllocation();
            case GROUP -> new GroupLoanAllocation();
        };
    }

    @SuppressWarnings("unchecked")
    private static LoanReceiptBase saveReceipt(LedgerRepositorySet repos, LoanReceiptBase receipt) {
        LoanReceiptRepository<LoanReceiptBase> repo = (LoanReceiptRepository<LoanReceiptBase>) repos.receipts();
        try {
            return repo.saveAndFlush(receipt);
        } catch (DataIntegrityViolationException ex) {
            String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
            if (msg != null && msg.contains("uk_loan_receipt_mode_reference")) {
                throw new ConflictException(
                    "REFERENCE_ALREADY_USED",
                    "Payment reference has already been used for this mode");
            }
            throw ex;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<LoanAllocationBase> saveAllocations(
        LedgerRepositorySet repos,
        List<LoanAllocationBase> allocations
    ) {
        LoanAllocationRepository<LoanAllocationBase> repo =
            (LoanAllocationRepository<LoanAllocationBase>) repos.allocations();
        return repo.saveAll(allocations);
    }

    @SuppressWarnings("unchecked")
    private static void saveInstallments(LedgerRepositorySet repos, List<LoanInstallmentBase> installments) {
        LoanInstallmentRepository<LoanInstallmentBase> repo =
            (LoanInstallmentRepository<LoanInstallmentBase>) repos.installments();
        repo.saveAll(installments);
    }

    @SuppressWarnings("unchecked")
    private static LoanAccountBase saveAccountAndFlush(LedgerRepositorySet repos, LoanAccountBase account) {
        LoanAccountRepository<LoanAccountBase> repo = (LoanAccountRepository<LoanAccountBase>) repos.accounts();
        return repo.saveAndFlush(account);
    }

    @SuppressWarnings("unchecked")
    private static LoanChargeBase saveChargeAndFlush(LedgerRepositorySet repos, LoanChargeBase charge) {
        LoanChargeRepository<LoanChargeBase> repo = (LoanChargeRepository<LoanChargeBase>) repos.charges();
        return repo.saveAndFlush(charge);
    }

    @SuppressWarnings("unchecked")
    private static void saveAccount(LedgerRepositorySet repos, LoanAccountBase account) {
        LoanAccountRepository<LoanAccountBase> repo = (LoanAccountRepository<LoanAccountBase>) repos.accounts();
        repo.save(account);
    }
}

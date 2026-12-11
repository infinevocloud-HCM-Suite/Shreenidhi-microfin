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
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.JournalEntryBase;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceipt;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.posting.PlannedAllocation.TargetKind;
import com.shreenidhi.microfin.ledger.posting.api.DuesResponse;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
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
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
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
            null
        );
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
                cmd.migratedFrom()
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
        boolean sameRef = Objects.equals(normalizedRef, existing.getReference());
        if (!sameAmount || !sameMode || !sameRef) {
            throw new ConflictException(
                "REQUEST_ID_REUSED",
                "requestId already used for a different receipt payload");
        }
        List<? extends LoanAllocationBase> allocations = repos.allocations().findByReceiptId(existing.getId());
        Dues duesAfter = PostingSupport.computeCurrentDues(repos, loan.getId(), existing.getReceiptDate());
        return PostingSupport.buildReceiptResponse(
            loanType,
            repos,
            loan,
            existing,
            allocations,
            duesAfter,
            null,
            true,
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
        String migratedFrom
    ) {
        List<? extends LoanInstallmentBase> openInstallments = repos.installments()
            .findByLoanIdAndStatusNotOrderBySeqNo(loan.getId(), InstallmentStatus.PAID);
        List<ChargeBalance> openCharges = PostingSupport.loadOpenCharges(repos, loan.getId());
        Dues duesBefore = DuesCalculator.compute(openInstallments, openCharges, receiptDate);

        checkCaps(duesBefore, scaledAmount, emiOnly);
        AllocationPlan plan = DuesCalculator.plan(duesBefore, scaledAmount, emiOnly);
        if (plan.total().compareTo(scaledAmount) != 0) {
            throw new IllegalStateException(
                "Allocation sum " + plan.total() + " does not equal receipt amount " + scaledAmount);
        }

        String receiptNumber = numberGenerator.next(NumberKind.RECEIPT, loanType, loan.getBranchId(), receiptDate);

        LoanReceiptBase receipt = newReceipt(loanType);
        receipt.setLoanId(loan.getId());
        receipt.setReceiptNumber(receiptNumber);
        receipt.setRequestId(requestId);
        receipt.setReceiptDate(receiptDate);
        receipt.setAmount(scaledAmount);
        receipt.setMode(mode);
        receipt.setReference(normalizedRef);
        receipt.setEmiOnly(emiOnly);
        receipt.setCollectedBy(collectedBy);
        receipt.setRecordedBy(recordedBy);
        receipt.setRecordedAt(AppTime.now(clock));
        receipt.setStatus(ReceiptStatus.POSTED);
        receipt.setLatitude(latitude);
        receipt.setLongitude(longitude);
        receipt.setMigratedFrom(migratedFrom);

        LoanReceiptBase savedReceipt = saveReceipt(repos, receipt);

        List<LoanAllocationBase> allocationEntities = new ArrayList<>(plan.allocations().size());
        Map<Long, BigDecimal> instAdded = new HashMap<>();
        Map<Long, BigDecimal> chargeAdded = new HashMap<>();

        for (PlannedAllocation planned : plan.allocations()) {
            LoanAllocationBase alloc = newAllocation(loanType);
            alloc.setReceiptId(savedReceipt.getId());
            alloc.setKind(planned.kind());
            alloc.setAmount(planned.amount());
            if (planned.targetKind() == TargetKind.CHARGE) {
                alloc.setChargeId(planned.targetId());
                chargeAdded.merge(planned.targetId(), planned.amount(), BigDecimal::add);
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

        List<ChargeBalance> remainingCharges = new ArrayList<>();
        for (ChargeBalance cb : openCharges) {
            BigDecimal paidNow = chargeAdded.getOrDefault(cb.chargeId(), BigDecimal.ZERO);
            BigDecimal nextBal = Money.scale(cb.balance().subtract(paidNow));
            if (nextBal.compareTo(BigDecimal.ZERO) > 0) {
                remainingCharges.add(new ChargeBalance(
                    cb.chargeId(),
                    cb.chargeType(),
                    cb.chargedOn(),
                    cb.amount(),
                    Money.scale(cb.paid().add(paidNow)),
                    nextBal
                ));
            }
        }
        Dues duesAfter = DuesCalculator.compute(openInstallments, remainingCharges, receiptDate);
        loan.setCachedOutstanding(duesAfter.maxCollectible());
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
            duesAfter.maxCollectible(),
            collectedBy,
            recordedBy,
            backdatedDays,
            backdateReason
        ));

        return PostingSupport.buildReceiptResponse(
            loanType,
            repos,
            loan,
            savedReceipt,
            savedAllocations,
            duesAfter,
            journalEntry.getId(),
            false,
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
    private static void saveAccount(LedgerRepositorySet repos, LoanAccountBase account) {
        LoanAccountRepository<LoanAccountBase> repo = (LoanAccountRepository<LoanAccountBase>) repos.accounts();
        repo.save(account);
    }
}

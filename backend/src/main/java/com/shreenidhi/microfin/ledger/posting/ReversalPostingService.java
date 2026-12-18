package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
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
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.ReversalKind;
import com.shreenidhi.microfin.ledger.domain.ReversalRequestBase;
import com.shreenidhi.microfin.ledger.domain.ReversalRequestRepository;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessReversalRequest;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanCharge;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.group.GroupReversalRequest;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Posts a reversing receipt, mirror allocations, instalment/outstanding updates, journal entries,
 * optional cheque-bounce charge, and {@link ReceiptReversed} event inside the caller's transaction
 * (T-38 rules 13–20).
 */
@Service
@RequiredArgsConstructor
public class ReversalPostingService {

    private static final String BOUNCE_CHARGE_SETTING = "receipt.bounce_charge";
    private static final int MAX_REASON_LENGTH = 500;

    private final LedgerRepositories ledgerRepositories;
    private final NumberGenerator numberGenerator;
    private final JournalService journalService;
    private final AppSettings appSettings;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /** Posts a reversal for an approved {@link ReversalRequestBase} under the loan lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public ReversalResult post(
        LoanType loanType,
        LoanAccountBase lockedLoan,
        LoanReceiptBase original,
        ReversalRequestBase request,
        Long approverId
    ) {
        LocalDate today = AppTime.today(clock);
        String requestId = "REV-" + String.format("%010d", request.getId());
        return postInternal(loanType, lockedLoan, original, request, approverId, today, requestId, null);
    }

    /**
     * Replays a legacy {@code PAYMENT_REVERSAL} without maker-checker or time window (T-38 §5, T-13).
     * Creates an already-approved {@link ReversalRequestBase} by {@link SystemUser#ID}.
     */
    @Transactional
    public ReversalResult replay(
        LoanType loanType,
        Long originalReceiptId,
        LocalDate reversalDate,
        String reason,
        String migratedFrom
    ) {
        boolean setActor = false;
        if (JobActor.get().isEmpty()) {
            JobActor.set(SystemUser.ID);
            setActor = true;
        }
        try {
            LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
            LoanReceiptBase original = repos.receipts().findById(originalReceiptId)
                .orElseThrow(() -> new IllegalArgumentException("Original receipt not found: " + originalReceiptId));
            LoanAccountBase lockedLoan = repos.accounts().lockById(original.getLoanId())
                .orElseThrow(() -> new IllegalStateException("Loan not found: " + original.getLoanId()));
            // Rule 4, re-checked under the loan lock: a replay must never post a second mirror.
            if (original.getReversesReceiptId() != null) {
                throw new ConflictException("RECEIPT_IS_REVERSAL", "A reversing receipt cannot be reversed");
            }
            if (repos.receipts().existsByReversesReceiptId(original.getId())) {
                throw new ConflictException("RECEIPT_ALREADY_REVERSED", "Receipt has already been reversed");
            }

            LocalDateTime now = AppTime.now(clock);
            ReversalRequestBase request = newReversalRequest(loanType);
            request.initApprovedForReplay(
                lockedLoan.getId(),
                original.getId(),
                truncate(reason, MAX_REASON_LENGTH),
                SystemUser.ID,
                now
            );
            ReversalRequestBase savedRequest = saveReversalRequest(repos, request);

            String requestId = "MIG-REV-" + migratedFrom;
            ReversalResult result = postInternal(
                loanType, lockedLoan, original, savedRequest, SystemUser.ID, reversalDate, requestId, migratedFrom);
            savedRequest.setReversalReceiptId(result.reversalReceiptId());
            saveReversalRequest(repos, savedRequest);
            return result;
        } finally {
            if (setActor) {
                JobActor.clear();
            }
        }
    }

    private ReversalResult postInternal(
        LoanType loanType,
        LoanAccountBase lockedLoan,
        LoanReceiptBase original,
        ReversalRequestBase request,
        Long approverId,
        LocalDate bookingDate,
        String requestId,
        String migratedFrom
    ) {
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        List<? extends LoanAllocationBase> originalAllocations = repos.allocations().findByReceiptId(original.getId());
        JournalEntryBase originalEntry = repos.journalEntries()
            .findBySourceTableAndSourceIdAndEntryType("loan_receipt", original.getId(), JournalEntryType.RECEIPT)
            .orElseThrow(() -> new IllegalStateException(
                "Missing RECEIPT journal entry for receipt " + original.getId()));

        String reversalNumber = numberGenerator.next(
            NumberKind.RECEIPT, loanType, lockedLoan.getBranchId(), bookingDate);

        Map<Long, BigDecimal> instDelta = new HashMap<>();
        Map<Long, BigDecimal> chargeDelta = new HashMap<>();
        BigDecimal mirrorSum = Money.scale(BigDecimal.ZERO);
        for (LoanAllocationBase alloc : originalAllocations) {
            BigDecimal mirrorAmt = Money.scale(alloc.getAmount().negate());
            mirrorSum = Money.scale(mirrorSum.add(mirrorAmt));
            if (alloc.getInstallmentId() != null) {
                instDelta.merge(alloc.getInstallmentId(), mirrorAmt, BigDecimal::add);
            }
            if (alloc.getChargeId() != null) {
                chargeDelta.merge(alloc.getChargeId(), mirrorAmt, BigDecimal::add);
            }
        }
        BigDecimal expectedNegAmount = Money.scale(original.getAmount().negate());
        if (mirrorSum.compareTo(expectedNegAmount) != 0) {
            throw new IllegalStateException(
                "Mirror allocation sum " + mirrorSum + " does not equal -" + original.getAmount());
        }

        List<LoanInstallmentBase> touchedInstallments = instDelta.isEmpty()
            ? List.of()
            : new ArrayList<>(repos.installments().findAllById(instDelta.keySet()));
        for (LoanInstallmentBase inst : touchedInstallments) {
            BigDecimal delta = instDelta.get(inst.getId());
            BigDecimal newPaid = Money.scale(inst.getPaidAmount().add(delta));
            if (newPaid.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalStateException(
                    "Instalment " + inst.getId() + " paid_amount would become negative: " + newPaid);
            }
            inst.setPaidAmount(newPaid);
            BigDecimal amountDue = Money.scale(inst.getAmountDue());
            if (newPaid.compareTo(amountDue) == 0) {
                inst.setStatus(InstallmentStatus.PAID);
            } else {
                inst.setPaidOn(null);
                if (inst.getDueDate().isBefore(bookingDate)) {
                    inst.setStatus(InstallmentStatus.OVERDUE);
                } else if (newPaid.compareTo(BigDecimal.ZERO) > 0) {
                    inst.setStatus(InstallmentStatus.PARTLY_PAID);
                } else {
                    inst.setStatus(InstallmentStatus.PENDING);
                }
            }
        }

        LoanChargeBase savedBounceCharge = null;
        Long bounceChargeJournalEntryId = null;
        BigDecimal bounceChargeAmount = BigDecimal.ZERO;
        if (request.getKind() == ReversalKind.CHEQUE_BOUNCE) {
            BigDecimal configured = Money.scale(appSettings.getDecimal(BOUNCE_CHARGE_SETTING));
            if (configured.compareTo(BigDecimal.ZERO) > 0) {
                bounceChargeAmount = configured;
                LoanChargeBase bounceCharge = newCharge(loanType);
                bounceCharge.setLoanId(lockedLoan.getId());
                bounceCharge.setChargeType(ChargeType.BOUNCE);
                bounceCharge.setAmount(configured);
                bounceCharge.setChargedOn(bookingDate);
                bounceCharge.setInstallmentId(null);
                bounceCharge.setPeriodKey("RCPT-" + original.getId());
                String refLabel = original.getReference() == null ? "" : original.getReference();
                bounceCharge.setReason(truncate(
                    "Cheque " + refLabel + " bounced: " + request.getReason(), MAX_REASON_LENGTH));
                bounceCharge.setApprovedBy(approverId);
                savedBounceCharge = saveCharge(repos, bounceCharge);
                bounceChargeJournalEntryId = journalService.postBounceCharge(loanType, savedBounceCharge).getId();
            }
        }

        Dues duesAfter = computeInMemoryDuesAfter(
            repos, lockedLoan.getId(), bookingDate, touchedInstallments, chargeDelta, savedBounceCharge);

        LoanReceiptBase reversalReceipt = newReceipt(loanType);
        reversalReceipt.setLoanId(lockedLoan.getId());
        reversalReceipt.setReceiptNumber(reversalNumber);
        reversalReceipt.setRequestId(requestId);
        reversalReceipt.setReceiptDate(bookingDate);
        reversalReceipt.setAmount(expectedNegAmount);
        reversalReceipt.setMode(original.getMode());
        reversalReceipt.setReference(null);
        reversalReceipt.setEmiOnly(original.isEmiOnly());
        reversalReceipt.setCollectedBy(original.getCollectedBy());
        reversalReceipt.setRecordedBy(approverId);
        reversalReceipt.setRecordedAt(AppTime.now(clock));
        reversalReceipt.setStatus(ReceiptStatus.POSTED);
        reversalReceipt.setReversesReceiptId(original.getId());
        reversalReceipt.setReversalReason(truncate(
            request.getKind().name() + ": " + request.getReason(), MAX_REASON_LENGTH));
        reversalReceipt.setOutstandingAfter(duesAfter.maxCollectible());
        reversalReceipt.setInstalmentDueAfter(duesAfter.instalmentDue());
        reversalReceipt.setChargesDueAfter(duesAfter.chargesDue());
        if (migratedFrom != null) {
            reversalReceipt.setMigratedFrom(migratedFrom);
        }
        LoanReceiptBase savedReversalReceipt = saveReceipt(repos, reversalReceipt);

        List<LoanAllocationBase> mirrorAllocations = new ArrayList<>(originalAllocations.size());
        for (LoanAllocationBase origAlloc : originalAllocations) {
            LoanAllocationBase mirror = newAllocation(loanType);
            mirror.setReceiptId(savedReversalReceipt.getId());
            mirror.setInstallmentId(origAlloc.getInstallmentId());
            mirror.setChargeId(origAlloc.getChargeId());
            mirror.setKind(origAlloc.getKind());
            mirror.setAmount(Money.scale(origAlloc.getAmount().negate()));
            mirrorAllocations.add(mirror);
        }
        saveAllocations(repos, mirrorAllocations);
        if (!touchedInstallments.isEmpty()) {
            saveInstallments(repos, touchedInstallments);
        }

        JournalEntryBase reversalEntry = journalService.postReversal(
            loanType, originalEntry.getId(), savedReversalReceipt);

        Dues flushedDues = PostingSupport.computeCurrentDues(repos, lockedLoan.getId(), bookingDate);
        if (duesAfter.maxCollectible().compareTo(flushedDues.maxCollectible()) != 0) {
            throw new IllegalStateException(
                "Projected dues " + duesAfter.maxCollectible()
                    + " mismatch flushed dues " + flushedDues.maxCollectible());
        }

        lockedLoan.setCachedOutstanding(duesAfter.maxCollectible());
        saveLoan(repos, lockedLoan);

        eventPublisher.publishEvent(new ReceiptReversed(
            loanType,
            lockedLoan.getId(),
            request.getId(),
            request.getKind(),
            original.getId(),
            original.getReceiptNumber(),
            savedReversalReceipt.getId(),
            savedReversalReceipt.getReceiptNumber(),
            savedReversalReceipt.getAmount(),
            savedBounceCharge != null ? savedBounceCharge.getId() : null,
            savedBounceCharge != null ? bounceChargeAmount : null,
            request.getRequestedBy(),
            approverId,
            request.getReason()
        ));

        return new ReversalResult(
            savedReversalReceipt.getId(),
            savedReversalReceipt.getReceiptNumber(),
            reversalEntry.getId(),
            savedBounceCharge != null ? savedBounceCharge.getId() : null,
            bounceChargeJournalEntryId,
            duesAfter.maxCollectible()
        );
    }

    private static Dues computeInMemoryDuesAfter(
        LedgerRepositorySet repos,
        Long loanId,
        LocalDate asOf,
        List<LoanInstallmentBase> touchedInstallments,
        Map<Long, BigDecimal> chargeDelta,
        LoanChargeBase newBounceCharge
    ) {
        Map<Long, LoanInstallmentBase> openById = new LinkedHashMap<>();
        for (LoanInstallmentBase inst : repos.installments()
            .findByLoanIdAndStatusNotOrderBySeqNo(loanId, InstallmentStatus.PAID)) {
            openById.put(inst.getId(), inst);
        }
        for (LoanInstallmentBase touched : touchedInstallments) {
            if (touched.getStatus() == InstallmentStatus.PAID) {
                openById.remove(touched.getId());
            } else {
                openById.put(touched.getId(), touched);
            }
        }
        List<LoanInstallmentBase> openInstallmentsAfter = openById.values().stream()
            .sorted(Comparator.comparingInt(LoanInstallmentBase::getSeqNo))
            .toList();

        List<? extends LoanChargeBase> positiveCharges = repos.charges()
            .findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(loanId, BigDecimal.ZERO);
        Set<Long> reversedIds = new HashSet<>(repos.charges().findReversedChargeIds(loanId));
        List<LoanChargeBase> activeCharges = new ArrayList<>();
        List<Long> activeIds = new ArrayList<>();
        for (LoanChargeBase c : positiveCharges) {
            if (!reversedIds.contains(c.getId())) {
                activeCharges.add(c);
                activeIds.add(c.getId());
            }
        }
        Map<Long, BigDecimal> paidByCharge = new HashMap<>();
        if (!activeIds.isEmpty()) {
            for (LoanAllocationBase alloc : repos.allocations().findByChargeIdIn(activeIds)) {
                if (alloc.getChargeId() != null) {
                    paidByCharge.merge(alloc.getChargeId(), Money.scale(alloc.getAmount()), BigDecimal::add);
                }
            }
        }
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        List<ChargeBalance> openChargesAfter = new ArrayList<>();
        for (LoanChargeBase charge : activeCharges) {
            if (newBounceCharge != null && newBounceCharge.getId().equals(charge.getId())) {
                continue;
            }
            BigDecimal amount = Money.scale(charge.getAmount());
            BigDecimal existingPaid = Money.scale(paidByCharge.getOrDefault(charge.getId(), zero));
            BigDecimal delta = Money.scale(chargeDelta.getOrDefault(charge.getId(), zero));
            BigDecimal paidAfter = Money.scale(existingPaid.add(delta));
            BigDecimal balanceAfter = Money.scale(amount.subtract(paidAfter));
            if (balanceAfter.compareTo(zero) > 0) {
                openChargesAfter.add(new ChargeBalance(
                    charge.getId(),
                    charge.getChargeType(),
                    charge.getChargedOn(),
                    amount,
                    paidAfter,
                    balanceAfter));
            }
        }
        if (newBounceCharge != null) {
            BigDecimal amt = Money.scale(newBounceCharge.getAmount());
            openChargesAfter.add(new ChargeBalance(
                newBounceCharge.getId(),
                newBounceCharge.getChargeType(),
                newBounceCharge.getChargedOn(),
                amt,
                zero,
                amt));
        }

        return DuesCalculator.compute(openInstallmentsAfter, openChargesAfter, asOf);
    }

    private static String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen);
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

    private static LoanChargeBase newCharge(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> new BusinessLoanCharge();
            case GROUP -> new GroupLoanCharge();
        };
    }

    private static ReversalRequestBase newReversalRequest(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> new BusinessReversalRequest();
            case GROUP -> new GroupReversalRequest();
        };
    }

    @SuppressWarnings("unchecked")
    private static LoanReceiptBase saveReceipt(LedgerRepositorySet repos, LoanReceiptBase receipt) {
        return ((LoanReceiptRepository<LoanReceiptBase>) repos.receipts()).saveAndFlush(receipt);
    }

    @SuppressWarnings("unchecked")
    private static void saveAllocations(LedgerRepositorySet repos, List<LoanAllocationBase> allocations) {
        ((LoanAllocationRepository<LoanAllocationBase>) repos.allocations()).saveAllAndFlush(allocations);
    }

    @SuppressWarnings("unchecked")
    private static void saveInstallments(LedgerRepositorySet repos, List<LoanInstallmentBase> installments) {
        ((LoanInstallmentRepository<LoanInstallmentBase>) repos.installments()).saveAllAndFlush(installments);
    }

    @SuppressWarnings("unchecked")
    private static LoanChargeBase saveCharge(LedgerRepositorySet repos, LoanChargeBase charge) {
        return ((LoanChargeRepository<LoanChargeBase>) repos.charges()).saveAndFlush(charge);
    }

    @SuppressWarnings("unchecked")
    private static void saveLoan(LedgerRepositorySet repos, LoanAccountBase loan) {
        ((LoanAccountRepository<LoanAccountBase>) repos.accounts()).saveAndFlush(loan);
    }

    @SuppressWarnings("unchecked")
    private static ReversalRequestBase saveReversalRequest(LedgerRepositorySet repos, ReversalRequestBase req) {
        return ((ReversalRequestRepository<ReversalRequestBase>) repos.reversalRequests()).saveAndFlush(req);
    }
}

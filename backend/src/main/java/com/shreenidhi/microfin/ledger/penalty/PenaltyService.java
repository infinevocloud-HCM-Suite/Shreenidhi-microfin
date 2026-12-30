package com.shreenidhi.microfin.ledger.penalty;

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
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.PenaltyRuleView;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.JournalEntryBase;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanCharge;
import com.shreenidhi.microfin.ledger.journal.JournalEntryRequest;
import com.shreenidhi.microfin.ledger.journal.JournalLineRequest;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.penalty.api.WaiveRequestDto;
import com.shreenidhi.microfin.ledger.penalty.api.WaiverResponse;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Writes penalty charges (nightly job) and penalty waivers, posting balanced journal entries and audit events. */
@Slf4j
@Service
@RequiredArgsConstructor
public class PenaltyService {

    private final PenaltyRepositories penaltyRepositories;
    private final PenaltyPlanner planner;
    private final PenaltyQueryService penaltyQueryService;
    private final ProductCatalog productCatalog;
    private final JournalService journalService;
    private final StaffReadService staffReadService;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;

    /** Evaluates and writes penalty charges for one loan on {@code runDate} in its own transaction. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int chargeLoan(LoanType loanType, Long loanId, LocalDate runDate) {
        LedgerRepositorySet repos = penaltyRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().lockById(loanId).orElse(null);
        if (loan == null || !PenaltyPlanner.OPEN_STATUSES.contains(loan.getStatus())) {
            return 0;
        }
        PenaltyRuleView rule = productCatalog.penaltyRuleOf(loan.getProductId());
        if (rule == null || rule.ruleType() == PenaltyRuleType.NONE) {
            return 0;
        }

        List<? extends LoanInstallmentBase> installments = repos.installments().findByLoanIdOrderBySeqNo(loanId);
        Map<String, BigDecimal> paidMemo = new HashMap<>();
        List<InstalmentSnapshot> rows = installments.stream()
            .map(inst -> new InstalmentSnapshot(
                inst.getId(),
                inst.getSeqNo(),
                inst.getDueDate(),
                Money.scale(inst.getAmountDue()),
                asAt -> paidMemo.computeIfAbsent(
                    inst.getId() + ":" + asAt,
                    k -> penaltyRepositories.paidAsAt(loanType, inst.getId(), asAt)
                )
            ))
            .toList();

        List<ChargeSnapshot> existing = penaltyRepositories.chargesOf(loanType, loanId);
        LoanSnapshot loanSnapshot = new LoanSnapshot(
            loan.getId(),
            loan.getStatus(),
            loan.getStartDate(),
            loan.getEndDate(),
            loan.getPenaltyStartDate(),
            Money.scale(loan.getInstalmentAmount()),
            loan.getProductId()
        );

        PenaltyPlan plan = planner.plan(loanSnapshot, rows, existing, rule, runDate);
        int written = 0;
        for (PlannedCharge pc : plan.charges()) {
            if (penaltyRepositories.penaltyExists(loanType, loanId, pc.periodKey(), pc.installmentId())) {
                continue;
            }
            LoanChargeBase saved = writeChargeAndJournal(
                repos,
                loanType,
                loanId,
                pc.installmentId(),
                pc.periodKey(),
                pc.amount(),
                pc.chargedOn(),
                pc.reason()
            );

            publisher.publishEvent(new PenaltyCharged(
                loanType,
                loanId,
                saved.getId(),
                pc.installmentId(),
                pc.periodKey(),
                pc.amount(),
                pc.dpd(),
                rule.ruleType()
            ));
            written++;
        }
        return written;
    }

    /**
     * Replays one historical legacy penalty charge during migration without planner or role checks (T-45 rule 17).
     * Idempotent by {@code legacyId} (stored in the reason tag because {@code loan_charge} has no
     * {@code migrated_from} column and T-45 adds no Flyway file).
     */
    @Transactional
    public LoanChargeBase replayCharge(LoanType loanType, MigrationPenaltyCommand cmd) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(cmd, "command must not be null");
        if (cmd.loanId() == null) {
            throw new IllegalArgumentException("loanId is required for penalty replay");
        }
        if (cmd.amount() == null || cmd.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Penalty amount must be positive");
        }
        if (cmd.chargedOn() == null) {
            throw new IllegalArgumentException("chargedOn is required for penalty replay");
        }
        String legacyId = requireLegacyId(cmd.legacyId());
        String tag = migrationTag(legacyId);

        boolean setActor = false;
        if (JobActor.get().isEmpty()) {
            JobActor.set(SystemUser.ID);
            setActor = true;
        }
        try {
            LedgerRepositorySet repos = penaltyRepositories.forType(loanType);
            LoanAccountBase loan = repos.accounts().lockById(cmd.loanId())
                .orElseThrow(() -> new NotFoundException("Loan", cmd.loanId()));

            List<? extends LoanChargeBase> existingCharges = repos.charges()
                .findByLoanIdOrderByChargedOnAscIdAsc(cmd.loanId());
            for (LoanChargeBase existing : existingCharges) {
                if (existing.getChargeType() == ChargeType.PENALTY && hasMigrationTag(existing.getReason(), tag)) {
                    return existing;
                }
            }

            if (!PenaltyPlanner.OPEN_STATUSES.contains(loan.getStatus())) {
                throw new ConflictException(PenaltyException.LOAN_NOT_OPEN,
                    "Penalties cannot be replayed on a loan with status " + loan.getStatus());
            }

            String periodKey = normalizePeriodKey(cmd.periodKey(), legacyId);
            BigDecimal amount = Money.scale(cmd.amount());
            String reason = appendMigrationTag(cmd.reason(), "Legacy penalty", tag);
            LoanChargeBase saved = writeChargeAndJournal(
                repos, loanType, cmd.loanId(), null, periodKey, amount, cmd.chargedOn(), reason);

            publisher.publishEvent(new PenaltyCharged(
                loanType,
                cmd.loanId(),
                saved.getId(),
                null,
                periodKey,
                amount,
                0L,
                PenaltyRuleType.NONE
            ));
            return saved;
        } finally {
            if (setActor) {
                JobActor.clear();
            }
        }
    }

    /** Waives the full open balance of one {@code PENALTY} charge within the caller's role limit. */
    @Transactional
    public WaiverResponse waive(LoanType loanType, Long loanId, Long chargeId, WaiveRequestDto dto, CurrentUser user) {
        ScopeFilter waiveScope = penaltyQueryService.resolveScope(user, PenaltyPermissions.PENALTY_WAIVE);
        LedgerRepositorySet repos = penaltyRepositories.forType(loanType);

        // Lock first: the locking read must be the transaction's first read of loan data, so that every
        // later read (charges, allocations) sees rows committed by a waiver or receipt we waited for
        // (REPEATABLE READ snapshot). Out of scope -> 404, and the rollback releases the lock.
        LoanAccountBase loan = repos.accounts().lockById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));
        LocalDate today = AppTime.today(clock);
        penaltyQueryService.assertLoanInScope(waiveScope, loanType, loan, today);

        if (!PenaltyPlanner.OPEN_STATUSES.contains(loan.getStatus())) {
            throw new ConflictException(PenaltyException.LOAN_NOT_OPEN,
                "Penalties cannot be waived on a loan with status " + loan.getStatus());
        }

        LoanChargeBase charge = repos.charges().findById(chargeId)
            .filter(c -> Objects.equals(c.getLoanId(), loanId))
            .orElseThrow(() -> new NotFoundException("Penalty", chargeId));
        if (charge.getChargeType() != ChargeType.PENALTY) {
            throw new ConflictException(PenaltyException.NOT_A_PENALTY,
                "Charge " + chargeId + " is not a penalty");
        }

        List<? extends LoanChargeBase> allCharges = repos.charges().findByLoanIdOrderByChargedOnAscIdAsc(loanId);
        Map<Long, BigDecimal> paidByCharge = penaltyRepositories.paidByCharge(loanType, loanId);
        BigDecimal zero = Money.scale(BigDecimal.ZERO);

        BigDecimal waivedSoFar = allCharges.stream()
            .filter(c -> c.getChargeType() == ChargeType.WAIVER && Objects.equals(c.getReversesChargeId(), chargeId))
            .map(c -> c.getAmount().abs())
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal paid = paidByCharge.getOrDefault(chargeId, zero);
        BigDecimal balance = Money.scale(Money.scale(charge.getAmount()).subtract(paid).subtract(waivedSoFar));
        if (balance.compareTo(zero) <= 0) {
            throw new ConflictException(PenaltyException.PENALTY_NOT_OPEN,
                "Penalty " + chargeId + " has no open balance");
        }

        BigDecimal limit = penaltyQueryService.waiveLimitOf(loanType, user);
        if (limit != null && balance.compareTo(limit) > 0) {
            throw new ForbiddenException(PenaltyException.WAIVE_LIMIT_EXCEEDED,
                "Your limit is " + limit.toPlainString());
        }

        String reason = dto == null || dto.reason() == null ? "" : dto.reason().trim();
        if (reason.length() < 5 || reason.length() > 200) {
            throw new PenaltyException(PenaltyException.WAIVE_REASON_REQUIRED,
                "Waive reason must be between 5 and 200 characters");
        }

        WaiverPosted posted = writeWaiverAndJournal(
            repos, loanType, loanId, charge, balance, today, reason, user.userId());

        BigDecimal unpaidTotalAfter = computeUnpaidTotalAfter(allCharges, paidByCharge, chargeId, balance, zero);
        String approvedByName = staffReadService.displayNames(List.of(user.userId())).get(user.userId());

        return new WaiverResponse(
            posted.waiver().getId(),
            chargeId,
            balance,
            reason,
            user.userId(),
            approvedByName,
            today,
            posted.journalEntry().getId(),
            unpaidTotalAfter
        );
    }

    /**
     * Replays one historical legacy penalty waiver during migration without scope or role-limit checks
     * (T-45 rule 17). Idempotent by {@code legacyId} on the target penalty charge.
     */
    @Transactional
    /**
     * Open balance of one penalty charge (amount less paid less waived), for the migration replay to size or skip a
     * legacy waiver before posting it (T-45 / T-14: a legacy waiver that no longer fits is listed, not quarantined).
     * Zero when the charge is missing or not a penalty. Read-only; no lock.
     */
    public BigDecimal replayOpenBalance(LoanType loanType, Long loanId, Long chargeId) {
        LedgerRepositorySet repos = penaltyRepositories.forType(loanType);
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        List<? extends LoanChargeBase> allCharges = repos.charges().findByLoanIdOrderByChargedOnAscIdAsc(loanId);
        LoanChargeBase penalty = allCharges.stream()
            .filter(c -> Objects.equals(c.getId(), chargeId) && c.getChargeType() == ChargeType.PENALTY)
            .findFirst()
            .orElse(null);
        if (penalty == null) {
            return zero;
        }
        BigDecimal waivedSoFar = allCharges.stream()
            .filter(c -> c.getChargeType() == ChargeType.WAIVER && Objects.equals(c.getReversesChargeId(), chargeId))
            .map(c -> c.getAmount().abs())
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal paid = penaltyRepositories.paidByCharge(loanType, loanId).getOrDefault(chargeId, zero);
        BigDecimal balance = Money.scale(Money.scale(penalty.getAmount()).subtract(paid).subtract(waivedSoFar));
        return balance.compareTo(zero) < 0 ? zero : balance;
    }

    public LoanChargeBase replayWaiver(LoanType loanType, MigrationWaiverCommand cmd) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(cmd, "command must not be null");
        if (cmd.loanId() == null || cmd.penaltyChargeId() == null) {
            throw new IllegalArgumentException("loanId and penaltyChargeId are required for waiver replay");
        }
        if (cmd.waivedOn() == null) {
            throw new IllegalArgumentException("waivedOn is required for waiver replay");
        }
        String legacyId = requireLegacyId(cmd.legacyId());
        String tag = migrationTag(legacyId);

        boolean setActor = false;
        if (JobActor.get().isEmpty()) {
            JobActor.set(SystemUser.ID);
            setActor = true;
        }
        try {
            LedgerRepositorySet repos = penaltyRepositories.forType(loanType);
            LoanAccountBase loan = repos.accounts().lockById(cmd.loanId())
                .orElseThrow(() -> new NotFoundException("Loan", cmd.loanId()));

            List<? extends LoanChargeBase> allCharges = repos.charges()
                .findByLoanIdOrderByChargedOnAscIdAsc(cmd.loanId());
            for (LoanChargeBase existing : allCharges) {
                if (existing.getChargeType() == ChargeType.WAIVER
                    && Objects.equals(existing.getReversesChargeId(), cmd.penaltyChargeId())
                    && hasMigrationTag(existing.getReason(), tag)) {
                    return existing;
                }
            }

            if (!PenaltyPlanner.OPEN_STATUSES.contains(loan.getStatus())) {
                throw new ConflictException(PenaltyException.LOAN_NOT_OPEN,
                    "Penalties cannot be waived on a loan with status " + loan.getStatus());
            }

            LoanChargeBase penalty = allCharges.stream()
                .filter(c -> Objects.equals(c.getId(), cmd.penaltyChargeId()))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Penalty", cmd.penaltyChargeId()));
            if (penalty.getChargeType() != ChargeType.PENALTY) {
                throw new ConflictException(PenaltyException.NOT_A_PENALTY,
                    "Charge " + cmd.penaltyChargeId() + " is not a penalty");
            }

            Map<Long, BigDecimal> paidByCharge = penaltyRepositories.paidByCharge(loanType, cmd.loanId());
            BigDecimal zero = Money.scale(BigDecimal.ZERO);
            BigDecimal waivedSoFar = allCharges.stream()
                .filter(c -> c.getChargeType() == ChargeType.WAIVER
                    && Objects.equals(c.getReversesChargeId(), cmd.penaltyChargeId()))
                .map(c -> c.getAmount().abs())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal paid = paidByCharge.getOrDefault(cmd.penaltyChargeId(), zero);
            BigDecimal openBalance = Money.scale(Money.scale(penalty.getAmount()).subtract(paid).subtract(waivedSoFar));
            if (openBalance.compareTo(zero) <= 0) {
                throw new ConflictException(PenaltyException.PENALTY_NOT_OPEN,
                    "Penalty " + cmd.penaltyChargeId() + " has no open balance");
            }

            BigDecimal waiverAmount = cmd.amount() == null ? openBalance : Money.scale(cmd.amount());
            if (waiverAmount.compareTo(zero) <= 0 || waiverAmount.compareTo(openBalance) > 0) {
                throw new ConflictException(PenaltyException.PENALTY_NOT_OPEN,
                    "Waiver amount " + waiverAmount + " exceeds open balance " + openBalance);
            }

            Long approverId = cmd.approvedBy() != null ? cmd.approvedBy() : SystemUser.ID;
            String reason = appendMigrationTag(cmd.reason(), "Legacy waiver", tag);
            return writeWaiverAndJournal(
                repos, loanType, cmd.loanId(), penalty, waiverAmount, cmd.waivedOn(), reason, approverId
            ).waiver();
        } finally {
            if (setActor) {
                JobActor.clear();
            }
        }
    }

    private LoanChargeBase writeChargeAndJournal(
        LedgerRepositorySet repos,
        LoanType loanType,
        Long loanId,
        Long installmentId,
        String periodKey,
        BigDecimal amount,
        LocalDate chargedOn,
        String reason
    ) {
        BigDecimal scaled = Money.scale(amount);
        LoanChargeBase charge = newCharge(loanType);
        charge.setLoanId(loanId);
        charge.setChargeType(ChargeType.PENALTY);
        charge.setInstallmentId(installmentId);
        charge.setPeriodKey(periodKey);
        charge.setAmount(scaled);
        charge.setChargedOn(chargedOn);
        charge.setReason(reason);
        charge.setApprovedBy(null);

        LoanChargeBase saved = saveAndFlushCharge(repos, charge);

        journalService.post(loanType, new JournalEntryRequest(
            JournalEntryType.CHARGE,
            chargedOn,
            loanId,
            "loan_charge",
            saved.getId(),
            reason,
            null,
            null,
            List.of(
                new JournalLineRequest(AccountCode.PENALTY_RECEIVABLE, Direction.DEBIT, scaled, null, reason),
                new JournalLineRequest(AccountCode.PENALTY_INCOME, Direction.CREDIT, scaled, null, reason)
            )
        ));
        return saved;
    }

    private WaiverPosted writeWaiverAndJournal(
        LedgerRepositorySet repos,
        LoanType loanType,
        Long loanId,
        LoanChargeBase penalty,
        BigDecimal waiverAmount,
        LocalDate waivedOn,
        String reason,
        Long approvedBy
    ) {
        BigDecimal scaled = Money.scale(waiverAmount);
        LoanChargeBase waiver = newCharge(loanType);
        waiver.setLoanId(loanId);
        waiver.setChargeType(ChargeType.WAIVER);
        waiver.setInstallmentId(penalty.getInstallmentId());
        waiver.setPeriodKey(penalty.getPeriodKey());
        waiver.setAmount(Money.scale(scaled.negate()));
        waiver.setReversesChargeId(penalty.getId());
        waiver.setReason(reason);
        waiver.setApprovedBy(approvedBy);
        waiver.setChargedOn(waivedOn);
        LoanChargeBase savedWaiver = saveAndFlushCharge(repos, waiver);

        JournalEntryBase journalEntry = journalService.post(loanType, new JournalEntryRequest(
            JournalEntryType.WAIVER,
            waivedOn,
            loanId,
            "loan_charge",
            savedWaiver.getId(),
            reason,
            null,
            null,
            List.of(
                new JournalLineRequest(AccountCode.PENALTY_INCOME, Direction.DEBIT, scaled, null, reason),
                new JournalLineRequest(AccountCode.PENALTY_RECEIVABLE, Direction.CREDIT, scaled, null, reason)
            )
        ));

        publisher.publishEvent(new PenaltyWaived(
            loanType,
            loanId,
            penalty.getId(),
            savedWaiver.getId(),
            scaled,
            reason,
            approvedBy
        ));
        return new WaiverPosted(savedWaiver, journalEntry);
    }

    private static String requireLegacyId(String legacyId) {
        if (legacyId == null || legacyId.isBlank()) {
            throw new IllegalArgumentException("legacyId is required for penalty migration replay");
        }
        return legacyId.trim();
    }

    private static String migrationTag(String legacyId) {
        return "[MIG:" + legacyId + "]";
    }

    private static boolean hasMigrationTag(String reason, String tag) {
        return reason != null && reason.contains(tag);
    }

    private static String appendMigrationTag(String rawReason, String fallback, String tag) {
        String base = (rawReason == null || rawReason.isBlank()) ? fallback : rawReason.trim();
        if (base.contains(tag)) {
            return base.length() <= 500 ? base : base.substring(0, 500);
        }
        int maxBaseLen = Math.max(0, 500 - tag.length() - 1);
        String clipped = base.length() <= maxBaseLen ? base : base.substring(0, maxBaseLen);
        return clipped.isEmpty() ? tag : clipped + " " + tag;
    }

    private static String normalizePeriodKey(String rawPeriod, String legacyId) {
        String val = (rawPeriod == null || rawPeriod.isBlank()) ? "MIG-" + legacyId : rawPeriod.trim();
        return val.length() <= 20 ? val : val.substring(0, 20);
    }

    private record WaiverPosted(LoanChargeBase waiver, JournalEntryBase journalEntry) {
    }

    private static BigDecimal computeUnpaidTotalAfter(
        List<? extends LoanChargeBase> allCharges,
        Map<Long, BigDecimal> paidByCharge,
        Long waivedChargeId,
        BigDecimal waivedAmount,
        BigDecimal zero
    ) {
        Map<Long, BigDecimal> waivedByPenalty = new HashMap<>();
        for (LoanChargeBase c : allCharges) {
            if (c.getChargeType() == ChargeType.WAIVER && c.getReversesChargeId() != null) {
                waivedByPenalty.merge(c.getReversesChargeId(), c.getAmount().abs(), BigDecimal::add);
            }
        }
        waivedByPenalty.merge(waivedChargeId, waivedAmount, BigDecimal::add);

        BigDecimal total = zero;
        for (LoanChargeBase c : allCharges) {
            if (c.getChargeType() != ChargeType.PENALTY) {
                continue;
            }
            BigDecimal open = Money.scale(c.getAmount())
                .subtract(paidByCharge.getOrDefault(c.getId(), zero))
                .subtract(waivedByPenalty.getOrDefault(c.getId(), zero));
            if (open.compareTo(zero) > 0) {
                total = Money.scale(total.add(open));
            }
        }
        return total;
    }

    @SuppressWarnings("unchecked")
    private static <T extends LoanChargeBase> T saveAndFlushCharge(LedgerRepositorySet repos, LoanChargeBase charge) {
        var repo = (com.shreenidhi.microfin.ledger.domain.LoanChargeRepository<T>) repos.charges();
        return repo.saveAndFlush((T) charge);
    }

    private static LoanChargeBase newCharge(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? new BusinessLoanCharge() : new GroupLoanCharge();
    }
}

package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.CashHandoverBase;
import com.shreenidhi.microfin.ledger.domain.CashHandoverRepository;
import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import com.shreenidhi.microfin.ledger.domain.JournalEntryBase;
import com.shreenidhi.microfin.ledger.domain.JournalLineRepository.AgentBalance;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.business.BusinessCashHandover;
import com.shreenidhi.microfin.ledger.domain.group.GroupCashHandover;
import com.shreenidhi.microfin.ledger.handover.HandoverFigures.Evaluation;
import com.shreenidhi.microfin.ledger.handover.api.ConfirmRequest;
import com.shreenidhi.microfin.ledger.handover.api.CutoverResult;
import com.shreenidhi.microfin.ledger.handover.api.DeclareRequest;
import com.shreenidhi.microfin.ledger.handover.api.HandoverRow;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Write operations for daily cash handovers and migration cut-over closing (T-37 rules 7–14). */
@Slf4j
@Service
@RequiredArgsConstructor
public class CashHandoverService {

    private static final DateTimeFormatter JOURNAL_DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final String MIGRATION_REMARKS = "Migration cut-over";

    private final LedgerRepositories ledgerRepositories;
    private final CashInHand cashInHand;
    private final JournalService journalService;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Transactional
    public HandoverRow declare(LoanType loanType, DeclareRequest request, CurrentUser user) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(user, "user must not be null");
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        Long agentId = user.userId();
        if (!staffReadService.isActiveInBranch(agentId, request.branchId())) {
            throw CashHandoverException.branchInvalid(request.branchId());
        }

        LocalDate today = AppTime.today(clock);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        CashHandoverBase row = lockOrCreateOpenRow(repos, agentId, request.branchId(), today, agentId);
        if (row.getStatus() != HandoverStatus.OPEN) {
            throw CashHandoverException.alreadyConfirmed();
        }

        BigDecimal previousDeclared = row.getDeclaredAmount();
        String previousRemarks = row.getRemarks();

        row.setBranchId(request.branchId());
        row.setDeclaredAmount(Money.scale(request.declaredAmount()));
        row.setDeclaredAt(AppTime.now(clock));
        row.setRemarks(HandoverFigures.trimToNull(request.remarks()));
        CashHandoverBase saved = saveHandover(repos, row);

        eventPublisher.publishEvent(new CashHandoverDeclared(
            loanType,
            saved.getId(),
            agentId,
            saved.getBranchId(),
            today,
            previousDeclared,
            saved.getDeclaredAmount(),
            saved.getStatus(),
            agentId,
            previousRemarks,
            saved.getRemarks()
        ));

        BigDecimal opening = cashInHand.inSchema(loanType, agentId, today.minusDays(1));
        BigDecimal collected = cashInHand.onDate(loanType, agentId, today);
        Map<Long, String> staffNames = staffReadService.displayNames(Set.of(agentId));
        Map<Long, String> branchNames = branchReadService.namesOf(Set.of(saved.getBranchId()));
        return CashHandoverSupport.toHandoverRow(saved, today, opening, collected, staffNames, branchNames);
    }

    @Transactional
    public HandoverRow confirm(LoanType loanType, ConfirmRequest request, CurrentUser user) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(user, "user must not be null");
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }

        ScopeFilter scope = CashHandoverSupport.resolveScope(user, CashHandoverPermissions.CASH_HANDOVER_CONFIRM);
        if (scope.isOwn()) {
            // Spec rule 9: confirm is scoped ALL or BRANCH only; OWN cannot confirm anyone's cash.
            throw new ForbiddenException("Access denied: confirming a handover needs scope ALL or BRANCH");
        }
        scope.assertBranch(request.branchId());

        if (request.agentUserId().equals(user.userId())) {
            throw new ForbiddenException(
                CashHandoverException.HANDOVER_SELF_CONFIRM,
                "You cannot confirm your own cash handover");
        }
        if (!staffReadService.isActiveInBranch(request.agentUserId(), request.branchId())) {
            throw CashHandoverException.agentInvalid(request.agentUserId(), request.branchId());
        }

        LocalDate today = AppTime.today(clock);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        CashHandoverBase row = lockOrCreateOpenRow(
            repos, request.agentUserId(), request.branchId(), today, user.userId());
        if (row.getStatus() != HandoverStatus.OPEN) {
            throw CashHandoverException.alreadyConfirmed();
        }

        BigDecimal collected = cashInHand.onDate(loanType, request.agentUserId(), today);
        BigDecimal opening = cashInHand.inSchema(loanType, request.agentUserId(), today.minusDays(1));
        Evaluation eval = HandoverFigures.evaluate(
            opening,
            collected,
            request.expectedAmount(),
            request.cashHanded(),
            request.remarks()
        );

        row.setOpeningBalance(eval.openingBalance());
        row.setCashCollected(eval.cashCollected());
        row.setCashHanded(eval.cashHanded());
        row.setShortfall(eval.shortfall());
        row.setStatus(eval.status());
        row.setReceivedBy(user.userId());
        row.setReceivedAt(AppTime.now(clock));
        row.setBranchId(request.branchId());
        if (eval.remarks() != null) {
            row.setRemarks(eval.remarks());
        }
        CashHandoverBase saved = saveAndFlushHandover(repos, row);

        Map<Long, String> staffNames = staffReadService.displayNames(Set.of(request.agentUserId(), user.userId()));
        Map<Long, String> branchNames = branchReadService.namesOf(Set.of(request.branchId()));
        String agentName = staffNames.getOrDefault(request.agentUserId(), "Agent " + request.agentUserId());
        String branchCode = branchReadService.codeOf(request.branchId()).orElse(String.valueOf(request.branchId()));

        Long journalEntryId = null;
        if (eval.cashHanded().compareTo(BigDecimal.ZERO) > 0) {
            String desc = "Cash handover " + agentName + " " + today.format(JOURNAL_DATE_FMT) + " branch " + branchCode;
            JournalEntryBase entry = journalService.postHandover(loanType, saved, desc);
            journalEntryId = entry.getId();
        }

        eventPublisher.publishEvent(new CashHandoverConfirmed(
            loanType,
            saved.getId(),
            saved.getAgentUserId(),
            saved.getBranchId(),
            today,
            eval.openingBalance(),
            eval.cashCollected(),
            eval.expected(),
            eval.cashHanded(),
            eval.shortfall(),
            eval.status(),
            journalEntryId,
            user.userId(),
            eval.remarks()
        ));

        return CashHandoverSupport.toHandoverRow(saved, today, null, null, staffNames, branchNames);
    }

    /** Closes migrated agents' cash-in-hand balances as of {@code cutoverDate} (T-13 / T-14 helper). */
    @Transactional
    public CutoverResult closeMigratedCash(LoanType loanType, LocalDate cutoverDate) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(cutoverDate, "cutoverDate must not be null");

        boolean setActor = false;
        if (JobActor.get().isEmpty()) {
            JobActor.set(SystemUser.ID);
            setActor = true;
        }
        try {
            LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
            List<AgentBalance> balances = cashInHand.byAgent(loanType, cutoverDate);
            int agents = 0;
            int skippedNegative = 0;
            int skippedNoReceipt = 0;
            BigDecimal total = Money.scale(BigDecimal.ZERO);

            List<Long> agentIds = balances.stream().map(AgentBalance::getAgentUserId).toList();
            Map<Long, String> staffNames = staffReadService.displayNames(agentIds);

            for (AgentBalance ab : balances) {
                Long agentId = ab.getAgentUserId();
                BigDecimal balance = ab.getBalance() == null ? Money.scale(BigDecimal.ZERO) : Money.scale(ab.getBalance());
                if (balance.compareTo(BigDecimal.ZERO) < 0) {
                    skippedNegative++;
                    continue;
                }
                if (balance.compareTo(BigDecimal.ZERO) == 0) {
                    continue;
                }
                if (repos.handovers().findByAgentUserIdAndHandoverDate(agentId, cutoverDate).isPresent()) {
                    continue;
                }

                Optional<Long> branchOpt = resolveLatestReceiptBranchId(repos, agentId, cutoverDate);
                if (branchOpt.isEmpty()) {
                    skippedNoReceipt++;
                    continue;
                }
                Long branchId = branchOpt.get();
                CashHandoverBase row = newHandover(loanType);
                row.setAgentUserId(agentId);
                row.setBranchId(branchId);
                row.setHandoverDate(cutoverDate);
                row.setOpeningBalance(balance);
                row.setCashCollected(Money.scale(BigDecimal.ZERO));
                row.setCashHanded(balance);
                row.setShortfall(Money.scale(BigDecimal.ZERO));
                row.setStatus(HandoverStatus.CONFIRMED);
                row.setReceivedBy(SystemUser.ID);
                row.setReceivedAt(AppTime.now(clock));
                row.setRemarks(MIGRATION_REMARKS);
                CashHandoverBase saved = saveAndFlushHandover(repos, row);

                String agentName = staffNames.getOrDefault(agentId, "Agent " + agentId);
                String branchCode = branchReadService.codeOf(branchId).orElse(String.valueOf(branchId));
                String desc = "Cash handover " + agentName + " " + cutoverDate.format(JOURNAL_DATE_FMT)
                    + " branch " + branchCode;
                journalService.postHandover(loanType, saved, desc);

                agents++;
                total = Money.scale(total.add(balance));
            }

            log.info("Migration cutover cash handover finished loanType={} cutoverDate={} agents={} total={} skippedNegative={}"
                    + " skippedNoReceipt={}",
                loanType, cutoverDate, agents, total.toPlainString(), skippedNegative, skippedNoReceipt);
            return new CutoverResult(agents, total, skippedNegative, skippedNoReceipt);
        } finally {
            if (setActor) {
                JobActor.clear();
            }
        }
    }

    /** Branch of the agent's latest receipt on or before the cut-over; empty when the agent has no receipt. */
    private Optional<Long> resolveLatestReceiptBranchId(LedgerRepositorySet repos, Long agentId, LocalDate cutoverDate) {
        Optional<? extends LoanReceiptBase> latestReceipt = repos.receipts()
            .findTopByCollectedByAndReceiptDateLessThanEqualOrderByReceiptDateDescIdDesc(agentId, cutoverDate);
        if (latestReceipt.isEmpty()) {
            return Optional.empty();
        }
        Long loanId = latestReceipt.get().getLoanId();
        return Optional.of(repos.accounts().findById(loanId)
            .map(LoanAccountBase::getBranchId)
            .orElseThrow(() -> new IllegalStateException("Loan not found for receipt loanId " + loanId)));
    }

    /**
     * Today's row for the agent, locked {@code FOR UPDATE}. When absent, it is inserted as {@code OPEN} with
     * {@code INSERT ... ON DUPLICATE KEY UPDATE}: a concurrent creator waits on the unique key instead of failing,
     * so no duplicate-key exception reaches Hibernate (which would mark this transaction rollback-only). The
     * existence check never loads the entity, so the locking read always hydrates the committed row.
     */
    private CashHandoverBase lockOrCreateOpenRow(
        LedgerRepositorySet repos,
        Long agentUserId,
        Long branchId,
        LocalDate handoverDate,
        Long actorId
    ) {
        if (!repos.handovers().existsByAgentUserIdAndHandoverDate(agentUserId, handoverDate)) {
            repos.handovers().insertOpenIfAbsent(agentUserId, branchId, handoverDate, AppTime.now(clock), actorId);
        }
        return repos.handovers()
            .lockByAgentUserIdAndHandoverDate(agentUserId, handoverDate)
            .orElseThrow();
    }

    private static CashHandoverBase newHandover(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> new BusinessCashHandover();
            case GROUP -> new GroupCashHandover();
        };
    }

    @SuppressWarnings("unchecked")
    private static CashHandoverBase saveHandover(LedgerRepositorySet repos, CashHandoverBase entity) {
        CashHandoverRepository<CashHandoverBase> repo = (CashHandoverRepository<CashHandoverBase>) repos.handovers();
        return repo.save(entity);
    }

    @SuppressWarnings("unchecked")
    private static CashHandoverBase saveAndFlushHandover(LedgerRepositorySet repos, CashHandoverBase entity) {
        CashHandoverRepository<CashHandoverBase> repo = (CashHandoverRepository<CashHandoverBase>) repos.handovers();
        return repo.saveAndFlush(entity);
    }
}

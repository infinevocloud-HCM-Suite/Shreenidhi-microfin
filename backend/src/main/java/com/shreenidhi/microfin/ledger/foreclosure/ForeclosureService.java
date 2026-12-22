package com.shreenidhi.microfin.ledger.foreclosure;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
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
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.ForeclosureBase;
import com.shreenidhi.microfin.ledger.domain.ForeclosureRepository;
import com.shreenidhi.microfin.ledger.domain.ForeclosureStatus;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.business.BusinessForeclosure;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.group.GroupForeclosure;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanCharge;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosureApproveDto;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosurePreviewResponse;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosureRejectDto;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosureRequestDto;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosureResponse;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosureSettleDto;
import com.shreenidhi.microfin.ledger.foreclosure.api.SettlementResponse;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.InstalmentBalance;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.posting.SettlementCommand;
import com.shreenidhi.microfin.ledger.posting.SettlementPosted;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.status.LoanStatusEvaluator;
import com.shreenidhi.microfin.ledger.status.LoanStatusService;
import com.shreenidhi.microfin.ledger.status.WriteOffCalculator;
import com.shreenidhi.microfin.ledger.status.WriteOffCalculator.WriteOffSplit;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Maker-checker foreclosure preview, approval, settlement, and migration replay service (T-12 §8). */
@Service
@RequiredArgsConstructor
public class ForeclosureService {

    private static final int MIN_TEXT_LENGTH = 10;
    private static final int MAX_TEXT_LENGTH = 500;
    private static final String SELF_APPROVED_PREFIX = "SELF-APPROVED: ";

    private final LedgerRepositories ledgerRepositories;
    private final LoanScopeGuard loanScopeGuard;
    private final ProductCatalog productCatalog;
    private final PostingService postingService;
    private final JournalService journalService;
    private final LoanStatusService loanStatusService;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final BorrowerNamePort borrowerNamePort;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Transactional(readOnly = true)
    public ForeclosurePreviewResponse preview(Long loanId, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ForeclosureSupport.requireWorkspace(user);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);

        LoanAccountBase loan = repos.accounts().findById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));
        LocalDate today = AppTime.today(clock);
        // Owner decision 2026-12-21: preview is allowed when the loan is in the request OR the approve scope.
        boolean inScope = false;
        for (String action : List.of(
            ForeclosurePermissions.FORECLOSURE_REQUEST, ForeclosurePermissions.FORECLOSURE_APPROVE)) {
            if (!inScope && user.hasAction(action)) {
                ScopeFilter scope = loanScopeGuard.resolveScope(user, action);
                inScope = loanScopeGuard.isLoanInScope(scope, loanType, loan, today);
            }
        }
        if (!inScope) {
            throw new NotFoundException("Loan", loanId);
        }

        if (!LoanStatusEvaluator.isOpen(loan.getStatus())) {
            throw ForeclosureException.loanNotOpen(loanId);
        }

        ProductTerms terms = productCatalog.termsOf(loan.getProductId());
        ForeclosureFigures figures = ForeclosureSupport.computeFigures(repos, loan, terms, today, null);
        return ForeclosureSupport.toPreviewResponse(
            loanType, loan, terms, figures, borrowerNamePort, branchReadService);
    }

    @Transactional
    public ForeclosureResponse request(Long loanId, ForeclosureRequestDto dto, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ForeclosureSupport.requireWorkspace(user);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, ForeclosurePermissions.FORECLOSURE_REQUEST);
        if (dto == null || dto.expectedSettlement() == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("expectedSettlement", "REQUIRED", "expectedSettlement is required")));
        }
        String remarks = normalizeOptionalText(dto.remarks(), "remarks");

        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().lockById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));
        LocalDate today = AppTime.today(clock);
        loanScopeGuard.assertLoanInScope(scope, loanType, loan, today);

        if (!LoanStatusEvaluator.isOpen(loan.getStatus())) {
            throw ForeclosureException.loanNotOpen(loanId);
        }
        // Rule 3 (NOTHING_OWED, raised by computeFigures) before rule 4 (one open request), per spec §8.
        ProductTerms terms = productCatalog.termsOf(loan.getProductId());
        ForeclosureFigures figures = ForeclosureSupport.computeFigures(repos, loan, terms, today, null);
        if (repos.foreclosures().findOpenByLoanId(loanId).isPresent()) {
            throw ForeclosureException.alreadyOpen(loanId);
        }
        ForeclosurePreviewResponse preview = ForeclosureSupport.toPreviewResponse(
            loanType, loan, terms, figures, borrowerNamePort, branchReadService);
        if (Money.scale(dto.expectedSettlement()).compareTo(figures.settlementAmount()) != 0) {
            throw ForeclosureException.amountChanged(preview);
        }

        LocalDateTime now = AppTime.now(clock);
        ForeclosureBase row = newForeclosure(loanType);
        row.setLoanId(loan.getId());
        row.setStatus(ForeclosureStatus.REQUESTED);
        row.setRequestedOn(today);
        row.setRequestedBy(user.userId());
        row.setRequestedAt(now);
        row.setRequestRemarks(remarks);
        applyFigures(row, figures);
        row.setRebateOverridden(false);
        row.setOverrideReason(null);

        ForeclosureBase saved;
        try {
            saved = saveAndFlush(repos, row);
        } catch (DataIntegrityViolationException ex) {
            if (isOpenLoanUniqueViolation(ex)) {
                throw ForeclosureException.alreadyOpen(loanId);
            }
            throw ex;
        }

        eventPublisher.publishEvent(new ForeclosureRequested(
            loanType,
            saved.getId(),
            loan.getId(),
            user.userId(),
            today,
            saved.getRebateAmount(),
            saved.getSettlementAmount(),
            saved.getRequestRemarks()
        ));

        return toResponse(loanType, repos, saved, loan, terms, preview, today, user);
    }

    @Transactional
    public ForeclosureResponse approve(Long id, ForeclosureApproveDto dto, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ForeclosureSupport.requireWorkspace(user);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, ForeclosurePermissions.FORECLOSURE_APPROVE);
        if (dto == null || dto.expectedSettlement() == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("expectedSettlement", "REQUIRED", "expectedSettlement is required")));
        }
        String note = normalizeOptionalText(dto.note(), "note");

        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Long loanId = repos.foreclosures().findLoanIdById(id)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));
        LoanAccountBase loan = repos.accounts().lockById(loanId)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));
        ForeclosureBase fcl = repos.foreclosures().lockById(id)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));

        LocalDate today = AppTime.today(clock);
        if (!loanScopeGuard.isLoanInScope(scope, loanType, loan, today)) {
            throw new NotFoundException("Foreclosure", id);
        }

        boolean selfApproved = Objects.equals(fcl.getRequestedBy(), user.userId());
        if (selfApproved && !ForeclosureSupport.canSelfApprove(user)) {
            throw ForeclosureException.selfApproval();
        }

        boolean pendingOrExpired = fcl.getStatus() == ForeclosureStatus.REQUESTED
            || ForeclosureSupport.isExpired(fcl, today);
        if (!pendingOrExpired) {
            throw ForeclosureException.notPending(fcl.getStatus().name());
        }

        if (!LoanStatusEvaluator.isOpen(loan.getStatus())) {
            throw ForeclosureException.loanNotOpen(loan.getId());
        }

        ProductTerms terms = productCatalog.termsOf(loan.getProductId());
        ForeclosureFigures defaultFigures = ForeclosureSupport.computeFigures(repos, loan, terms, today, null);
        BigDecimal capM = defaultFigures.rebateCap();

        boolean overridden = dto.rebateAmount() != null;
        String overrideReason = null;
        ForeclosureFigures chosenFigures = defaultFigures;
        if (overridden) {
            if (!user.hasAction(ForeclosurePermissions.FORECLOSURE_REBATE_OVERRIDE)) {
                throw new ForbiddenException(
                    "Missing permission: " + ForeclosurePermissions.FORECLOSURE_REBATE_OVERRIDE);
            }
            ScopeFilter overrideScope = loanScopeGuard.resolveScope(
                user, ForeclosurePermissions.FORECLOSURE_REBATE_OVERRIDE);
            if (!loanScopeGuard.isLoanInScope(overrideScope, loanType, loan, today)) {
                throw new ForbiddenException(
                    "Foreclosure rebate override is outside caller scope for loan " + loan.getId());
            }
            BigDecimal overrideVal = validateScale2(dto.rebateAmount(), capM);
            if (overrideVal.compareTo(BigDecimal.ZERO) < 0 || overrideVal.compareTo(capM) > 0) {
                throw ForeclosureException.rebateOutOfRange(capM);
            }
            overrideReason = validateRequiredText(
                dto.overrideReason(), ForeclosureException::overrideReasonRequired);
            chosenFigures = ForeclosureSupport.computeFigures(repos, loan, terms, today, overrideVal);
        }

        ForeclosurePreviewResponse preview = ForeclosureSupport.toPreviewResponse(
            loanType, loan, terms, chosenFigures, borrowerNamePort, branchReadService);
        if (Money.scale(dto.expectedSettlement()).compareTo(chosenFigures.settlementAmount()) != 0) {
            throw ForeclosureException.amountChanged(preview);
        }

        String formattedNote = formatDecisionNote(note, selfApproved);
        applyFigures(fcl, chosenFigures);
        fcl.setRebateOverridden(overridden);
        fcl.setOverrideReason(overrideReason);
        fcl.setStatus(ForeclosureStatus.APPROVED);
        fcl.setApprovedOn(today);
        fcl.setDecidedBy(user.userId());
        fcl.setDecidedAt(AppTime.now(clock));
        fcl.setDecisionNote(formattedNote);

        ForeclosureBase saved = saveAndFlush(repos, fcl);

        eventPublisher.publishEvent(new ForeclosureApproved(
            loanType,
            saved.getId(),
            loan.getId(),
            saved.getRequestedBy(),
            saved.getDecidedBy(),
            saved.getApprovedOn(),
            saved.getRebateComputed(),
            saved.getRebateAmount(),
            saved.isRebateOverridden(),
            saved.getOverrideReason(),
            selfApproved,
            saved.getSettlementAmount(),
            saved.getDecisionNote()
        ));

        return toResponse(loanType, repos, saved, loan, terms, preview, today, user);
    }

    @Transactional
    public ForeclosureResponse reject(Long id, ForeclosureRejectDto dto, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ForeclosureSupport.requireWorkspace(user);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, ForeclosurePermissions.FORECLOSURE_APPROVE);

        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Long loanId = repos.foreclosures().findLoanIdById(id)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));
        LoanAccountBase loan = repos.accounts().lockById(loanId)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));
        ForeclosureBase fcl = repos.foreclosures().lockById(id)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));

        LocalDate today = AppTime.today(clock);
        if (!loanScopeGuard.isLoanInScope(scope, loanType, loan, today)) {
            throw new NotFoundException("Foreclosure", id);
        }

        boolean selfDecided = Objects.equals(fcl.getRequestedBy(), user.userId());
        if (selfDecided && !ForeclosureSupport.canSelfApprove(user)) {
            throw ForeclosureException.selfApproval();
        }
        if (fcl.getStatus() != ForeclosureStatus.REQUESTED && fcl.getStatus() != ForeclosureStatus.APPROVED) {
            throw ForeclosureException.notPending(fcl.getStatus().name());
        }

        String rawNote = dto != null ? dto.note() : null;
        String trimmedNote = validateRequiredText(rawNote, ForeclosureException::decisionNoteRequired);
        String formattedNote = formatDecisionNote(trimmedNote, selfDecided);

        fcl.setStatus(ForeclosureStatus.REJECTED);
        fcl.setDecidedBy(user.userId());
        fcl.setDecidedAt(AppTime.now(clock));
        fcl.setDecisionNote(formattedNote);
        ForeclosureBase saved = saveAndFlush(repos, fcl);

        eventPublisher.publishEvent(new ForeclosureRejected(
            loanType,
            saved.getId(),
            loan.getId(),
            saved.getRequestedBy(),
            saved.getDecidedBy(),
            false,
            selfDecided,
            saved.getDecisionNote()
        ));

        ProductTerms terms = productCatalog.termsOf(loan.getProductId());
        return toResponse(loanType, repos, saved, loan, terms, null, today, user);
    }

    @Transactional
    public ForeclosureResponse withdraw(Long id, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ForeclosureSupport.requireWorkspace(user);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, ForeclosurePermissions.FORECLOSURE_REQUEST);

        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Long loanId = repos.foreclosures().findLoanIdById(id)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));
        LoanAccountBase loan = repos.accounts().lockById(loanId)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));
        ForeclosureBase fcl = repos.foreclosures().lockById(id)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));

        LocalDate today = AppTime.today(clock);
        if (!loanScopeGuard.isLoanInScope(scope, loanType, loan, today)) {
            throw new NotFoundException("Foreclosure", id);
        }
        if (!Objects.equals(fcl.getRequestedBy(), user.userId())) {
            throw new ForbiddenException("Only the requester may withdraw this foreclosure");
        }
        if (fcl.getStatus() != ForeclosureStatus.REQUESTED) {
            throw ForeclosureException.notPending(fcl.getStatus().name());
        }

        fcl.setStatus(ForeclosureStatus.REJECTED);
        fcl.setDecidedBy(user.userId());
        fcl.setDecidedAt(AppTime.now(clock));
        fcl.setDecisionNote("Withdrawn by requester");
        ForeclosureBase saved = saveAndFlush(repos, fcl);

        eventPublisher.publishEvent(new ForeclosureRejected(
            loanType,
            saved.getId(),
            loan.getId(),
            saved.getRequestedBy(),
            saved.getDecidedBy(),
            true,
            false,
            saved.getDecisionNote()
        ));

        ProductTerms terms = productCatalog.termsOf(loan.getProductId());
        return toResponse(loanType, repos, saved, loan, terms, null, today, user);
    }

    @Transactional
    public SettlementResponse settle(Long id, ForeclosureSettleDto dto, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ForeclosureSupport.requireWorkspace(user);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, ForeclosurePermissions.FORECLOSURE_SETTLE);
        if (dto == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("body", "REQUIRED", "Request body is required")));
        }

        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Long loanId = repos.foreclosures().findLoanIdById(id)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));
        LoanAccountBase loan = repos.accounts().lockById(loanId)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));
        ForeclosureBase fcl = repos.foreclosures().lockById(id)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));

        LocalDate today = AppTime.today(clock);
        if (!loanScopeGuard.isLoanInScope(scope, loanType, loan, today)) {
            throw new NotFoundException("Foreclosure", id);
        }

        ProductTerms terms = productCatalog.termsOf(loan.getProductId());

        // Step 2: idempotent replay check on (loan_id, request_id)
        if (dto.requestId() != null) {
            Optional<? extends LoanReceiptBase> existingReceipt =
                repos.receipts().findByLoanIdAndRequestId(loan.getId(), dto.requestId());
            if (existingReceipt.isPresent()) {
                if (fcl.getStatus() == ForeclosureStatus.SETTLED
                    && Objects.equals(fcl.getReceiptId(), existingReceipt.get().getId())) {
                    SettlementPosted replayed = postingService.postSettlement(
                        loanType,
                        loan,
                        new SettlementCommand(dto.requestId(), dto.amount(), dto.mode(), dto.reference()),
                        Map.of(),
                        Money.scale(fcl.getRebateAmount()),
                        user.userId()
                    );
                    ForeclosureResponse fclResp = toResponse(loanType, repos, fcl, loan, terms, null, today, user);
                    return new SettlementResponse(fclResp, replayed.receipt());
                }
                throw new ConflictException(
                    "REQUEST_ID_REUSED",
                    "requestId already used for a different receipt payload");
            }
        }

        // Step 3: status, same-day approval, open loan, fresh figures check
        if (fcl.getStatus() != ForeclosureStatus.APPROVED) {
            throw ForeclosureException.notApproved(fcl.getStatus().name());
        }
        if (!today.equals(fcl.getApprovedOn())) {
            throw ForeclosureException.approvalExpired();
        }
        if (!LoanStatusEvaluator.isOpen(loan.getStatus())) {
            throw ForeclosureException.loanNotOpen(loan.getId());
        }

        ForeclosureFigures freshDefault = ForeclosureSupport.computeFigures(repos, loan, terms, today, null);
        BigDecimal approvedTotal = Money.scale(fcl.getTotalOutstanding());
        BigDecimal approvedRebate = Money.scale(fcl.getRebateAmount());
        if (freshDefault.totalOutstanding().compareTo(approvedTotal) != 0
            || approvedRebate.compareTo(freshDefault.rebateCap()) > 0) {
            ForeclosurePreviewResponse currentPreview = ForeclosureSupport.toPreviewResponse(
                loanType, loan, terms, freshDefault, borrowerNamePort, branchReadService);
            throw ForeclosureException.amountChanged(currentPreview);
        }

        ForeclosureFigures figures = ForeclosureSupport.computeFigures(
            repos, loan, terms, today, approvedRebate);
        BigDecimal suppliedAmount = Money.scale(dto.amount());
        if (suppliedAmount.compareTo(figures.settlementAmount()) != 0) {
            throw ForeclosureException.settlementAmountMismatch(figures.settlementAmount());
        }

        // Step 4: settlement receipt through PostingService
        SettlementPosted posted = postingService.postSettlement(
            loanType,
            loan,
            new SettlementCommand(dto.requestId(), dto.amount(), dto.mode(), dto.reference()),
            figures.withheldByInstalment(),
            figures.rebate(),
            user.userId()
        );

        // Step 5: REBATE charge & journal if R > 0
        Long rebateChargeId = postRebateIfPositive(loanType, repos, loan.getId(), fcl, figures.rebate(), today);

        // Step 6: verify loan journal nets are zero for the four receivable/unearned accounts
        journalService.assertForeclosureNetsZero(loanType, loan.getId());

        // Step 7: FORECLOSED status
        Dues remainingDues = PostingSupport.computeCurrentDues(repos, loan.getId(), today);
        int dpd = LoanStatusEvaluator.dpd(remainingDues.instalments(), today);
        String statusReason = truncate(
            "Foreclosed: settlement receipt " + posted.receipt().receiptNumber()
                + ", rebate " + figures.rebate(),
            MAX_TEXT_LENGTH);
        loanStatusService.changeStatus(
            loanType, repos, loan, com.shreenidhi.microfin.ledger.domain.LoanStatus.FORECLOSED,
            today, user.userId(), statusReason, dpd);

        // Step 8: update foreclosure row, publish event, return combined response
        LocalDateTime now = AppTime.now(clock);
        fcl.setStatus(ForeclosureStatus.SETTLED);
        fcl.setReceiptId(posted.receipt().id());
        fcl.setRebateChargeId(rebateChargeId);
        fcl.setSettledBy(user.userId());
        fcl.setSettledAt(now);
        ForeclosureBase saved = saveAndFlush(repos, fcl);

        eventPublisher.publishEvent(new ForeclosureSettled(
            loanType,
            saved.getId(),
            loan.getId(),
            posted.receipt().id(),
            posted.receipt().receiptNumber(),
            rebateChargeId,
            user.userId(),
            today,
            figures.principalOutstanding(),
            figures.interestCharged(),
            figures.penaltyOutstanding(),
            figures.feeOutstanding(),
            figures.rebate(),
            figures.settlementAmount()
        ));

        ForeclosureResponse fclResp = toResponse(loanType, repos, saved, loan, terms, null, today, user);
        ReceiptResponse receiptWithFcl = withForeclosureInfo(posted.receipt(), saved.getId(), figures.rebate());
        return new SettlementResponse(fclResp, receiptWithFcl);
    }

    /** Replays a legacy settled foreclosure during migration without scope, maker-checker, or same-day checks (T-12 §8). */
    @Transactional
    public SettlementResponse replay(LoanType loanType, ForeclosureReplayCommand cmd) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(cmd, "command must not be null");
        boolean setActor = false;
        if (JobActor.get().isEmpty()) {
            JobActor.set(SystemUser.ID);
            setActor = true;
        }
        try {
            LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
            LoanAccountBase loan = repos.accounts().lockById(cmd.loanId())
                .orElseThrow(() -> new NotFoundException("Loan", cmd.loanId()));
            if (!LoanStatusEvaluator.isOpen(loan.getStatus())) {
                throw ForeclosureException.loanNotOpen(loan.getId());
            }
            if (repos.foreclosures().findOpenByLoanId(loan.getId()).isPresent()) {
                throw ForeclosureException.alreadyOpen(loan.getId());
            }

            Dues dues = PostingSupport.computeCurrentDues(repos, loan.getId(), cmd.settlementDate());
            WriteOffSplit split = WriteOffCalculator.split(dues);
            BigDecimal rebate = Money.scale(cmd.rebateAmount() == null ? BigDecimal.ZERO : cmd.rebateAmount());
            Map<Long, BigDecimal> withheld = distributeLegacyWithheld(dues, rebate);

            LocalDateTime now = AppTime.now(clock);
            Long decidedBy = cmd.approvedByUserId() != null ? cmd.approvedByUserId() : SystemUser.ID;
            ForeclosureBase row = newForeclosure(loanType);
            row.setLoanId(loan.getId());
            row.setStatus(ForeclosureStatus.APPROVED);
            row.setRequestedOn(cmd.settlementDate());
            row.setRequestedBy(decidedBy);
            row.setRequestedAt(now);
            row.setRequestRemarks(truncate(cmd.remarks(), MAX_TEXT_LENGTH));
            row.setQuoteDate(cmd.settlementDate());
            row.setPrincipalOutstanding(split.principal());
            row.setInterestUnpaid(split.interest());
            row.setUnearnedInterest(rebate);
            row.setRebateComputed(rebate);
            row.setRebateAmount(rebate);
            row.setPenaltyOutstanding(split.penalty());
            row.setFeeOutstanding(split.fee());
            row.setTotalOutstanding(split.total());
            row.setSettlementAmount(Money.scale(cmd.settlementAmount()));
            row.setRebateOverridden(false);
            row.setApprovedOn(cmd.settlementDate());
            row.setDecidedBy(decidedBy);
            row.setDecidedAt(now);
            ForeclosureBase inserted = saveAndFlush(repos, row);

            String requestId = "MIG-FCL-" + cmd.legacyId();
            SettlementPosted posted = postingService.postSettlement(
                loanType,
                loan,
                new SettlementCommand(requestId, cmd.settlementAmount(), cmd.mode(), cmd.reference()),
                withheld,
                rebate,
                cmd.settlementDate(),
                SystemUser.ID,
                requestId
            );

            Long rebateChargeId = postRebateIfPositive(
                loanType, repos, loan.getId(), inserted, rebate, cmd.settlementDate());
            journalService.assertForeclosureNetsZero(loanType, loan.getId());

            Dues remainingDues = PostingSupport.computeCurrentDues(repos, loan.getId(), cmd.settlementDate());
            int dpd = LoanStatusEvaluator.dpd(remainingDues.instalments(), cmd.settlementDate());
            String statusReason = truncate(
                "Foreclosed (migrated): settlement receipt " + posted.receipt().receiptNumber()
                    + ", rebate " + rebate,
                MAX_TEXT_LENGTH);
            loanStatusService.changeStatus(
                loanType, repos, loan, com.shreenidhi.microfin.ledger.domain.LoanStatus.FORECLOSED,
                cmd.settlementDate(), SystemUser.ID, statusReason, dpd);

            inserted.setStatus(ForeclosureStatus.SETTLED);
            inserted.setReceiptId(posted.receipt().id());
            inserted.setRebateChargeId(rebateChargeId);
            inserted.setSettledBy(SystemUser.ID);
            inserted.setSettledAt(now);
            ForeclosureBase saved = saveAndFlush(repos, inserted);

            eventPublisher.publishEvent(new ForeclosureSettled(
                loanType,
                saved.getId(),
                loan.getId(),
                posted.receipt().id(),
                posted.receipt().receiptNumber(),
                rebateChargeId,
                SystemUser.ID,
                cmd.settlementDate(),
                split.principal(),
                Money.scale(split.interest().subtract(rebate)),
                split.penalty(),
                split.fee(),
                rebate,
                Money.scale(cmd.settlementAmount())
            ));

            ProductTerms terms = productCatalog.termsOf(loan.getProductId());
            String borrowerName = borrowerNamePort.nameOf(loanType, loan.getBorrowerId()).orElse(null);
            String branchName = branchReadService.nameOf(loan.getBranchId()).orElse("");
            ForeclosureResponse fclResp = new ForeclosureResponse(
                saved.getId(),
                saved.getLoanId(),
                loan.getLoanNumber(),
                borrowerName,
                branchName,
                terms.name(),
                saved.getStatus(),
                saved.getRequestedOn(),
                saved.getRequestedBy(),
                "",
                saved.getRequestedAt(),
                saved.getRequestRemarks(),
                saved.getQuoteDate(),
                saved.getPrincipalOutstanding(),
                saved.getInterestUnpaid(),
                saved.getUnearnedInterest(),
                saved.getRebateComputed(),
                saved.getRebateAmount(),
                saved.getPenaltyOutstanding(),
                saved.getFeeOutstanding(),
                saved.getTotalOutstanding(),
                saved.getSettlementAmount(),
                saved.isRebateOverridden(),
                saved.getOverrideReason(),
                saved.getApprovedOn(),
                saved.getDecidedBy(),
                "",
                saved.getDecidedAt(),
                saved.getDecisionNote(),
                saved.getReceiptId(),
                posted.receipt().receiptNumber(),
                saved.getRebateChargeId(),
                saved.getSettledBy(),
                "",
                saved.getSettledAt(),
                false,
                false,
                false,
                false,
                null
            );
            ReceiptResponse receiptWithFcl = withForeclosureInfo(posted.receipt(), saved.getId(), rebate);
            return new SettlementResponse(fclResp, receiptWithFcl);
        } finally {
            if (setActor) {
                JobActor.clear();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Long postRebateIfPositive(
        LoanType loanType,
        LedgerRepositorySet repos,
        Long loanId,
        ForeclosureBase fcl,
        BigDecimal rebate,
        LocalDate chargedOn
    ) {
        if (rebate.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        LoanChargeBase charge = loanType == LoanType.BUSINESS
            ? new BusinessLoanCharge()
            : new GroupLoanCharge();
        charge.setLoanId(loanId);
        charge.setChargeType(ChargeType.REBATE);
        charge.setAmount(Money.scale(rebate.negate()));
        charge.setChargedOn(chargedOn);
        charge.setInstallmentId(null);
        charge.setPeriodKey("FCL-" + fcl.getId());
        charge.setReversesChargeId(null);
        String reason = "Foreclosure rebate: unearned interest";
        if (fcl.isRebateOverridden() && fcl.getOverrideReason() != null) {
            reason = truncate(reason + "; override: " + fcl.getOverrideReason(), MAX_TEXT_LENGTH);
        }
        charge.setReason(reason);
        charge.setApprovedBy(fcl.getDecidedBy());
        LoanChargeBase savedCharge = ((LoanChargeRepository<LoanChargeBase>) repos.charges()).saveAndFlush(charge);
        journalService.postRebate(loanType, savedCharge);
        return savedCharge.getId();
    }

    private ForeclosureResponse toResponse(
        LoanType loanType,
        LedgerRepositorySet repos,
        ForeclosureBase fcl,
        LoanAccountBase loan,
        ProductTerms terms,
        ForeclosurePreviewResponse currentPreview,
        LocalDate today,
        CurrentUser user
    ) {
        Set<Long> staffIds = new HashSet<>();
        staffIds.add(fcl.getRequestedBy());
        if (fcl.getDecidedBy() != null) {
            staffIds.add(fcl.getDecidedBy());
        }
        if (fcl.getSettledBy() != null) {
            staffIds.add(fcl.getSettledBy());
        }
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);
        String borrowerName = borrowerNamePort.nameOf(loanType, loan.getBorrowerId()).orElse(null);
        String branchName = branchReadService.nameOf(loan.getBranchId()).orElse("");
        return ForeclosureSupport.toResponse(
            loanType,
            repos,
            fcl,
            loan,
            terms,
            staffNames,
            borrowerName,
            branchName,
            currentPreview,
            today,
            user,
            loanScopeGuard
        );
    }

    private static Map<Long, BigDecimal> distributeLegacyWithheld(Dues dues, BigDecimal rebate) {
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        if (rebate.compareTo(zero) <= 0) {
            return Map.of();
        }
        Map<Long, BigDecimal> withheld = new LinkedHashMap<>();
        BigDecimal remaining = Money.scale(rebate);
        List<InstalmentBalance> list = dues.instalments();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (remaining.compareTo(zero) <= 0) {
                break;
            }
            InstalmentBalance inst = list.get(i);
            BigDecimal interestPaidBefore = inst.paidAmount().min(inst.interestDue());
            BigDecimal interestLeft = Money.scale(inst.interestDue().subtract(interestPaidBefore).max(zero));
            BigDecimal take = Money.scale(remaining.min(interestLeft));
            if (take.compareTo(zero) > 0) {
                withheld.put(inst.installmentId(), take);
                remaining = Money.scale(remaining.subtract(take));
            }
        }
        if (remaining.compareTo(zero) != 0) {
            throw new IllegalArgumentException(
                "Legacy rebate " + rebate + " exceeds unpaid interest across instalments; remaining=" + remaining);
        }
        return Map.copyOf(withheld);
    }

    private static ReceiptResponse withForeclosureInfo(
        ReceiptResponse receipt,
        Long foreclosureId,
        BigDecimal rebateAmount
    ) {
        return new ReceiptResponse(
            receipt.id(),
            receipt.receiptNumber(),
            receipt.loanId(),
            receipt.loanNumber(),
            receipt.borrowerName(),
            receipt.branchName(),
            receipt.receiptDate(),
            receipt.recordedAt(),
            receipt.amount(),
            receipt.mode(),
            receipt.modeLabel(),
            receipt.reference(),
            receipt.emiOnly(),
            receipt.status(),
            receipt.collectedBy(),
            receipt.collectedByName(),
            receipt.recordedBy(),
            receipt.recordedByName(),
            receipt.penaltyApplied(),
            receipt.feeApplied(),
            receipt.interestApplied(),
            receipt.principalApplied(),
            receipt.allocations(),
            receipt.outstandingAfter(),
            receipt.instalmentDueAfter(),
            receipt.chargesDueAfter(),
            receipt.journalEntryId(),
            receipt.replayed(),
            receipt.reversesReceiptId(),
            receipt.reversesReceiptNumber(),
            receipt.reversalReason(),
            receipt.reversedByReceiptId(),
            receipt.reversedByReceiptNumber(),
            receipt.reversedByReceiptDate(),
            receipt.reversedByReason(),
            receipt.reversedByUserId(),
            receipt.reversedByUserName(),
            receipt.reversal(),
            new ReceiptResponse.ForeclosureInfo(foreclosureId, Money.scale(rebateAmount))
        );
    }

    private static void applyFigures(ForeclosureBase row, ForeclosureFigures figures) {
        row.setQuoteDate(figures.quoteDate());
        row.setPrincipalOutstanding(figures.principalOutstanding());
        row.setInterestUnpaid(figures.interestUnpaid());
        row.setUnearnedInterest(figures.unearnedInterest());
        row.setRebateComputed(figures.rebateCap());
        row.setRebateAmount(figures.rebate());
        row.setPenaltyOutstanding(figures.penaltyOutstanding());
        row.setFeeOutstanding(figures.feeOutstanding());
        row.setTotalOutstanding(figures.totalOutstanding());
        row.setSettlementAmount(figures.settlementAmount());
    }

    private static BigDecimal validateScale2(BigDecimal value, BigDecimal capM) {
        if (value.stripTrailingZeros().scale() > Money.SCALE) {
            throw ForeclosureException.rebateOutOfRange(capM);
        }
        return Money.scale(value);
    }

    private static String normalizeOptionalText(String raw, String field) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_TEXT_LENGTH) {
            throw new FieldValidationException(List.of(
                new FieldValidationError(field, "SIZE", field + " cannot exceed " + MAX_TEXT_LENGTH + " characters")));
        }
        return trimmed;
    }

    private static String validateRequiredText(
        String raw,
        java.util.function.Supplier<ForeclosureException> onInvalid
    ) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.length() < MIN_TEXT_LENGTH || trimmed.length() > MAX_TEXT_LENGTH) {
            throw onInvalid.get();
        }
        return trimmed;
    }

    private static String formatDecisionNote(String note, boolean selfApproved) {
        if (!selfApproved) {
            return note;
        }
        String prefixed = note == null ? SELF_APPROVED_PREFIX.trim() : SELF_APPROVED_PREFIX + note;
        return truncate(prefixed, MAX_TEXT_LENGTH);
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        return s.substring(0, max);
    }

    private static ForeclosureBase newForeclosure(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> new BusinessForeclosure();
            case GROUP -> new GroupForeclosure();
        };
    }

    @SuppressWarnings("unchecked")
    private static ForeclosureBase saveAndFlush(LedgerRepositorySet repos, ForeclosureBase entity) {
        return ((ForeclosureRepository<ForeclosureBase>) repos.foreclosures()).saveAndFlush(entity);
    }

    private static boolean isOpenLoanUniqueViolation(DataIntegrityViolationException ex) {
        String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
        return msg != null && msg.contains("uk_fcl_open_loan");
    }
}

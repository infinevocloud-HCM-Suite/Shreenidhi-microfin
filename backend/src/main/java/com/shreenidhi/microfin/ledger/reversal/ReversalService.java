package com.shreenidhi.microfin.ledger.reversal;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.ReversalKind;
import com.shreenidhi.microfin.ledger.domain.ReversalRequestBase;
import com.shreenidhi.microfin.ledger.domain.ReversalRequestRepository;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessReversalRequest;
import com.shreenidhi.microfin.ledger.domain.group.GroupReversalRequest;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.posting.ReversalPostingService;
import com.shreenidhi.microfin.ledger.posting.ReversalResult;
import com.shreenidhi.microfin.ledger.reversal.api.ReversalRequestDto;
import com.shreenidhi.microfin.ledger.reversal.api.ReversalRow;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Maker-checker workflow for receipt reversal and cheque bounce requests (T-38 rules 1–12, 21). */
@Service
@RequiredArgsConstructor
public class ReversalService {

    private static final int MIN_TEXT_LENGTH = 10;
    private static final int MAX_TEXT_LENGTH = 500;
    private static final String SELF_APPROVED_PREFIX = "SELF-APPROVED: ";

    private final LedgerRepositories ledgerRepositories;
    private final LoanOwnership loanOwnership;
    private final ReversalSettings reversalSettings;
    private final ReversalPostingService reversalPostingService;
    private final AuditLogService auditLogService;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /** Creates a {@code PENDING} reversal or cheque-bounce request (rules 1–8). */
    @Transactional
    public ReversalRow request(Long receiptId, ReversalRequestDto cmd, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        Objects.requireNonNull(cmd, "cmd must not be null");
        LoanType loanType = requireWorkspace(user);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);

        ScopeFilter scope = PostingSupport.resolveScope(user, ReversalPermissions.COLLECTION_REVERSAL_REQUEST);
        LoanReceiptBase receipt = repos.receipts().findById(receiptId)
            .orElseThrow(() -> new NotFoundException("Receipt", receiptId));
        LoanAccountBase loan = repos.accounts().lockById(receipt.getLoanId())
            .orElseThrow(() -> new NotFoundException("Receipt", receiptId));

        LocalDate today = AppTime.today(clock);
        PostingSupport.assertLoanInScope(scope, loanType, loan, today, loanOwnership, "Receipt", receiptId);

        String trimmedReason = validateReason(cmd.reason());
        ReversalKind kind = Objects.requireNonNull(cmd.kind(), "kind must not be null");
        ReversalGuards.check(receipt, loan, kind, today, reversalSettings, repos);

        ReversalRequestBase req = newRequest(loanType);
        req.setLoanId(loan.getId());
        req.setReceiptId(receipt.getId());
        req.setKind(kind);
        req.setStatus(ReversalStatus.PENDING);
        req.setReason(trimmedReason);
        req.setRequestedBy(user.userId());
        req.setRequestedAt(AppTime.now(clock));

        ReversalRequestBase saved;
        try {
            saved = saveAndFlush(repos, req);
        } catch (DataIntegrityViolationException ex) {
            if (isPendingUniqueViolation(ex)) {
                throw new ConflictException(
                    "REVERSAL_ALREADY_PENDING",
                    "A reversal request is already pending for this receipt");
            }
            throw ex;
        }

        auditLogService.record(new AuditEvent(
            schemaOf(loanType),
            "receipt_reversal_request",
            saved.getId(),
            AuditAction.INSERT,
            null,
            snapshot(saved),
            saved.getReason()
        ));

        return buildRow(repos, loan, receipt, saved, null, null, user);
    }

    /** Approves a {@code PENDING} reversal request and posts the reversing receipt (rules 9, 11, 21). */
    public ReversalRow approve(Long requestId, String note, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Long loanId = repos.reversalRequests().findLoanIdById(requestId)
            .orElseThrow(() -> new NotFoundException("ReversalRequest", requestId));

        return transactionTemplate.execute(status -> {
            LoanAccountBase loan = repos.accounts().lockById(loanId)
                .orElseThrow(() -> new NotFoundException("ReversalRequest", requestId));
            ReversalRequestBase req = repos.reversalRequests().lockById(requestId)
                .orElseThrow(() -> new NotFoundException("ReversalRequest", requestId));

            ScopeFilter scope = PostingSupport.resolveScope(user, ReversalPermissions.COLLECTION_REVERSAL_APPROVE);
            PostingSupport.assertLoanInScope(
                scope, loanType, loan, AppTime.today(clock), loanOwnership, "ReversalRequest", requestId);

            if (req.getStatus() != ReversalStatus.PENDING) {
                throw new ConflictException(
                    "REVERSAL_NOT_PENDING",
                    "Reversal request is already " + req.getStatus());
            }

            boolean isSelf = checkSelfApproval(req, user);
            String formattedNote = formatApproveNote(note, isSelf);

            LoanReceiptBase original = repos.receipts().findById(req.getReceiptId())
                .orElseThrow(() -> new NotFoundException("Receipt", req.getReceiptId()));
            ReversalGuards.checkForApproval(original, loan, repos);

            RequestSnapshot before = snapshot(req);
            ReversalResult result = reversalPostingService.post(loanType, loan, original, req, user.userId());

            LocalDateTime now = AppTime.now(clock);
            req.setStatus(ReversalStatus.APPROVED);
            req.setDecidedBy(user.userId());
            req.setDecidedAt(now);
            req.setDecisionNote(formattedNote);
            req.setReversalReceiptId(result.reversalReceiptId());
            req.setBounceChargeId(result.bounceChargeId());
            ReversalRequestBase saved = saveAndFlush(repos, req);

            auditLogService.record(new AuditEvent(
                schemaOf(loanType),
                "receipt_reversal_request",
                saved.getId(),
                AuditAction.UPDATE,
                before,
                snapshot(saved),
                formattedNote
            ));

            LoanReceiptBase revReceipt = repos.receipts().findById(result.reversalReceiptId()).orElse(null);
            LoanChargeBase bounceCharge = result.bounceChargeId() != null
                ? repos.charges().findById(result.bounceChargeId()).orElse(null) : null;
            return buildRow(repos, loan, original, saved, revReceipt, bounceCharge, user);
        });
    }

    /** Rejects a {@code PENDING} reversal request with a mandatory note (rules 9, 10). */
    public ReversalRow reject(Long requestId, String note, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Long loanId = repos.reversalRequests().findLoanIdById(requestId)
            .orElseThrow(() -> new NotFoundException("ReversalRequest", requestId));

        return transactionTemplate.execute(status -> {
            LoanAccountBase loan = repos.accounts().lockById(loanId)
                .orElseThrow(() -> new NotFoundException("ReversalRequest", requestId));
            ReversalRequestBase req = repos.reversalRequests().lockById(requestId)
                .orElseThrow(() -> new NotFoundException("ReversalRequest", requestId));

            ScopeFilter scope = PostingSupport.resolveScope(user, ReversalPermissions.COLLECTION_REVERSAL_APPROVE);
            PostingSupport.assertLoanInScope(
                scope, loanType, loan, AppTime.today(clock), loanOwnership, "ReversalRequest", requestId);

            if (req.getStatus() != ReversalStatus.PENDING) {
                throw new ConflictException(
                    "REVERSAL_NOT_PENDING",
                    "Reversal request is already " + req.getStatus());
            }

            boolean isSelf = checkSelfApproval(req, user);
            String trimmedNote = validateDecisionNote(note);
            String storedNote = isSelf ? truncate(SELF_APPROVED_PREFIX + trimmedNote, MAX_TEXT_LENGTH) : trimmedNote;

            RequestSnapshot before = snapshot(req);
            req.setStatus(ReversalStatus.REJECTED);
            req.setDecidedBy(user.userId());
            req.setDecidedAt(AppTime.now(clock));
            req.setDecisionNote(storedNote);
            ReversalRequestBase saved = saveAndFlush(repos, req);

            auditLogService.record(new AuditEvent(
                schemaOf(loanType),
                "receipt_reversal_request",
                saved.getId(),
                AuditAction.UPDATE,
                before,
                snapshot(saved),
                storedNote
            ));

            LoanReceiptBase original = repos.receipts().findById(req.getReceiptId()).orElse(null);
            return buildRow(repos, loan, original, saved, null, null, user);
        });
    }

    /** Cancels a {@code PENDING} request by its maker (rule 12). */
    public ReversalRow cancel(Long requestId, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);

        ScopeFilter scope = PostingSupport.resolveScope(user, ReversalPermissions.COLLECTION_REVERSAL_REQUEST);
        Long loanId = repos.reversalRequests().findLoanIdById(requestId)
            .orElseThrow(() -> new NotFoundException("ReversalRequest", requestId));

        return transactionTemplate.execute(status -> {
            LoanAccountBase loan = repos.accounts().lockById(loanId)
                .orElseThrow(() -> new NotFoundException("ReversalRequest", requestId));
            PostingSupport.assertLoanInScope(
                scope, loanType, loan, AppTime.today(clock), loanOwnership, "ReversalRequest", requestId);
            ReversalRequestBase req = repos.reversalRequests().lockById(requestId)
                .orElseThrow(() -> new NotFoundException("ReversalRequest", requestId));

            if (!Objects.equals(req.getRequestedBy(), user.userId())) {
                throw new ForbiddenException("Only the maker can cancel this reversal request");
            }
            if (req.getStatus() != ReversalStatus.PENDING) {
                throw new ConflictException(
                    "REVERSAL_NOT_PENDING",
                    "Reversal request is already " + req.getStatus());
            }

            RequestSnapshot before = snapshot(req);
            req.setStatus(ReversalStatus.CANCELLED);
            ReversalRequestBase saved = saveAndFlush(repos, req);

            auditLogService.record(new AuditEvent(
                schemaOf(loanType),
                "receipt_reversal_request",
                saved.getId(),
                AuditAction.UPDATE,
                before,
                snapshot(saved),
                "Cancelled by maker"
            ));

            LoanReceiptBase original = repos.receipts().findById(req.getReceiptId()).orElse(null);
            return buildRow(repos, loan, original, saved, null, null, user);
        });
    }

    private static boolean checkSelfApproval(ReversalRequestBase req, CurrentUser user) {
        boolean isSelf = Objects.equals(req.getRequestedBy(), user.userId());
        if (isSelf && !ReversalQueryService.isSelfApprovalAllowed(user)) {
            throw new ForbiddenException(
                "REVERSAL_SELF_APPROVAL",
                "Maker cannot approve or reject their own reversal request without ALL scope on both actions");
        }
        return isSelf;
    }

    private static String validateReason(String reason) {
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.length() < MIN_TEXT_LENGTH || trimmed.length() > MAX_TEXT_LENGTH) {
            throw new ReversalException(
                "REVERSAL_REASON_REQUIRED",
                "Reason must be between 10 and 500 characters");
        }
        return trimmed;
    }

    private static String validateDecisionNote(String note) {
        String trimmed = note == null ? "" : note.trim();
        if (trimmed.length() < MIN_TEXT_LENGTH || trimmed.length() > MAX_TEXT_LENGTH) {
            throw new ReversalException(
                "DECISION_NOTE_REQUIRED",
                "Decision note must be between 10 and 500 characters");
        }
        return trimmed;
    }

    private static String formatApproveNote(String note, boolean isSelf) {
        String trimmed = note == null ? "" : note.trim();
        if (trimmed.length() > MAX_TEXT_LENGTH) {
            trimmed = trimmed.substring(0, MAX_TEXT_LENGTH);
        }
        if (isSelf) {
            return truncate(SELF_APPROVED_PREFIX + trimmed, MAX_TEXT_LENGTH);
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private ReversalRow buildRow(
        LedgerRepositorySet repos,
        LoanAccountBase loan,
        LoanReceiptBase receipt,
        ReversalRequestBase req,
        LoanReceiptBase revReceipt,
        LoanChargeBase bounceCharge,
        CurrentUser user
    ) {
        Set<Long> staffIds = new HashSet<>();
        staffIds.add(req.getRequestedBy());
        if (req.getDecidedBy() != null) {
            staffIds.add(req.getDecidedBy());
        }
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);
        String branchName = branchReadService.nameOf(loan.getBranchId()).orElse("");
        boolean approveInScope = ReversalQueryService.isLoanInScope(
            user,
            ReversalPermissions.COLLECTION_REVERSAL_APPROVE,
            requireWorkspace(user),
            loan,
            AppTime.today(clock),
            loanOwnership
        );
        return ReversalQueryService.toRow(
            req, loan, receipt, revReceipt, bounceCharge, branchName, staffNames, user, approveInScope);
    }

    private static boolean isPendingUniqueViolation(DataIntegrityViolationException ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur.getMessage() != null && cur.getMessage().contains("uk_rrr_pending")) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private static String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen);
    }

    private static LoanType requireWorkspace(CurrentUser user) {
        if (user.loanType() == null) {
            throw new IllegalStateException("Workspace loanType is required");
        }
        return user.loanType();
    }

    private static String schemaOf(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "sn_business" : "sn_group";
    }

    private static ReversalRequestBase newRequest(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> new BusinessReversalRequest();
            case GROUP -> new GroupReversalRequest();
        };
    }

    @SuppressWarnings("unchecked")
    private static ReversalRequestBase saveAndFlush(LedgerRepositorySet repos, ReversalRequestBase req) {
        return ((ReversalRequestRepository<ReversalRequestBase>) repos.reversalRequests()).saveAndFlush(req);
    }

    private static RequestSnapshot snapshot(ReversalRequestBase req) {
        return new RequestSnapshot(
            req.getId(),
            req.getLoanId(),
            req.getReceiptId(),
            req.getKind(),
            req.getStatus(),
            req.getReason(),
            req.getRequestedBy(),
            req.getRequestedAt(),
            req.getDecidedBy(),
            req.getDecidedAt(),
            req.getDecisionNote(),
            req.getReversalReceiptId(),
            req.getBounceChargeId()
        );
    }

    private record RequestSnapshot(
        Long id,
        Long loanId,
        Long receiptId,
        ReversalKind kind,
        ReversalStatus status,
        String reason,
        Long requestedBy,
        LocalDateTime requestedAt,
        Long decidedBy,
        LocalDateTime decidedAt,
        String decisionNote,
        Long reversalReceiptId,
        Long bounceChargeId
    ) {
    }
}

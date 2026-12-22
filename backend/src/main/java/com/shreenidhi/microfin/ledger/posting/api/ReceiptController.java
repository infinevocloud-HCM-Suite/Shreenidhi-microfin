package com.shreenidhi.microfin.ledger.posting.api;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.ReceiptCommand;
import com.shreenidhi.microfin.ledger.posting.ReceiptQueryService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for recording receipts, checking loan dues, and viewing receipts. */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ReceiptController {

    private final PostingService postingService;
    private final ReceiptQueryService receiptQueryService;
    private final LedgerRepositories ledgerRepositories;
    private final LoanOwnership loanOwnership;
    private final Validator validator;
    private final Clock clock;

    @PostMapping("/loans/{loanId}/receipts")
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_RECORD + "')")
    public ResponseEntity<ReceiptResponse> recordReceipt(
        @PathVariable Long loanId,
        @RequestBody ReceiptRequestDto body
    ) {
        Set<ConstraintViolation<ReceiptRequestDto>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        CurrentUser user = CurrentUsers.require();
        ReceiptCommand cmd = new ReceiptCommand(
            loanId,
            body.requestId(),
            body.amount(),
            body.mode(),
            body.reference(),
            Boolean.TRUE.equals(body.emiOnly()),
            body.receiptDate(),
            body.reason(),
            body.collectedBy(),
            body.latitude(),
            body.longitude()
        );
        ReceiptResponse response = postingService.postReceipt(cmd, user);
        if (response.replayed()) {
            return ResponseEntity.ok(response);
        }
        return ResponseEntity.created(URI.create("/api/receipts/" + response.id())).body(response);
    }

    @GetMapping("/loans/{loanId}/dues")
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_RECORD + "')")
    public DuesResponse dues(
        @PathVariable Long loanId,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
        @RequestParam(required = false) BigDecimal amount,
        @RequestParam(defaultValue = "false") boolean emiOnly
    ) {
        CurrentUser user = CurrentUsers.require();
        LoanType loanType = user.loanType();
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().findById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));

        ScopeFilter scope = new ScopeFilter(
            CollectionPermissions.COLLECTION_RECORD,
            user.scopeOf(CollectionPermissions.COLLECTION_RECORD).orElseThrow(),
            user.userId(),
            user.branchIds()
        );
        LocalDate effectiveDate = asOf != null ? asOf : AppTime.today(clock);
        if (scope.isBranch() && !scope.allowsBranch(loan.getBranchId())) {
            throw new NotFoundException("Loan", loanId);
        }
        if (scope.isOwn() && !loanOwnership.holds(loanType, loanId, user.userId(), effectiveDate)) {
            throw new NotFoundException("Loan", loanId);
        }
        return postingService.dues(loanType, loanId, asOf, amount, emiOnly);
    }

    @GetMapping("/loans/{loanId}/receipts")
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_VIEW + "')")
    public Page<ReceiptSummary> listReceipts(
        @PathVariable Long loanId,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        List<FieldValidationError> errors = new ArrayList<>();
        if (page < 0) {
            errors.add(new FieldValidationError("page", "MIN", "page must be >= 0"));
        }
        if (size < 1 || size > 100) {
            errors.add(new FieldValidationError("size", "SIZE", "size must be between 1 and 100"));
        }
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
        CurrentUser user = CurrentUsers.require();
        return receiptQueryService.list(user.loanType(), loanId, PageRequest.of(page, size), user);
    }

    @GetMapping("/receipts/by-number")
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_VIEW + "')")
    public ReceiptResponse findReceiptByNumber(@RequestParam(required = false) String receiptNumber) {
        if (receiptNumber == null || receiptNumber.isBlank()) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("receiptNumber", "REQUIRED", "receiptNumber is required")));
        }
        CurrentUser user = CurrentUsers.require();
        return receiptQueryService.receiptByNumber(user.loanType(), receiptNumber, user);
    }

    @GetMapping("/receipts/{id}")
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_VIEW + "')")
    public ReceiptResponse getReceipt(@PathVariable Long id) {
        CurrentUser user = CurrentUsers.require();
        return receiptQueryService.get(user.loanType(), id, user);
    }

    @GetMapping("/loans/by-number")
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_VIEW + "')")
    public LoanLookup findLoanByNumber(@RequestParam(required = false) String loanNumber) {
        if (loanNumber == null || loanNumber.isBlank()) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("loanNumber", "REQUIRED", "loanNumber is required")));
        }
        CurrentUser user = CurrentUsers.require();
        return receiptQueryService.byNumber(user.loanType(), loanNumber, user);
    }
}

package com.shreenidhi.microfin.ledger.reversal.api;

import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import com.shreenidhi.microfin.ledger.reversal.ReversalPermissions;
import com.shreenidhi.microfin.ledger.reversal.ReversalQueryService;
import com.shreenidhi.microfin.ledger.reversal.ReversalService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for receipt reversal and cheque bounce requests (T-38 §7). */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ReversalController {

    private final ReversalService reversalService;
    private final ReversalQueryService reversalQueryService;
    private final Validator validator;

    @PostMapping("/receipts/{receiptId}/reversal-requests")
    @PreAuthorize("hasAuthority('" + ReversalPermissions.COLLECTION_REVERSAL_REQUEST + "')")
    public ResponseEntity<ReversalRow> createRequest(
        @PathVariable Long receiptId,
        @RequestBody ReversalRequestDto body
    ) {
        validate(body);
        CurrentUser user = CurrentUsers.require();
        ReversalRow row = reversalService.request(receiptId, body, user);
        return ResponseEntity.created(URI.create("/api/receipt-reversals/" + row.id())).body(row);
    }

    @GetMapping("/receipt-reversals")
    @PreAuthorize("hasAuthority('" + ReversalPermissions.COLLECTION_REVERSAL_VIEW + "')")
    public Page<ReversalRow> list(
        @RequestParam(required = false) String status,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        List<FieldValidationError> errors = new ArrayList<>();
        ReversalStatus parsedStatus = ReversalStatus.PENDING;
        if (status != null && !status.isBlank()) {
            try {
                parsedStatus = ReversalStatus.valueOf(status.trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                errors.add(new FieldValidationError("status", "INVALID", "Invalid status: " + status));
            }
        }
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
        return reversalQueryService.list(parsedStatus, PageRequest.of(page, size), user);
    }

    @GetMapping("/receipt-reversals/{id}")
    @PreAuthorize("hasAuthority('" + ReversalPermissions.COLLECTION_REVERSAL_VIEW + "')")
    public ReversalDetail get(@PathVariable Long id) {
        CurrentUser user = CurrentUsers.require();
        return reversalQueryService.get(id, user);
    }

    @PostMapping("/receipt-reversals/{id}/approve")
    @PreAuthorize("hasAuthority('" + ReversalPermissions.COLLECTION_REVERSAL_APPROVE + "')")
    public ReversalRow approve(
        @PathVariable Long id,
        @RequestBody(required = false) DecisionDto body
    ) {
        if (body != null) {
            validate(body);
        }
        CurrentUser user = CurrentUsers.require();
        return reversalService.approve(id, body != null ? body.note() : null, user);
    }

    @PostMapping("/receipt-reversals/{id}/reject")
    @PreAuthorize("hasAuthority('" + ReversalPermissions.COLLECTION_REVERSAL_APPROVE + "')")
    public ReversalRow reject(
        @PathVariable Long id,
        @RequestBody(required = false) DecisionDto body
    ) {
        if (body != null) {
            validate(body);
        }
        CurrentUser user = CurrentUsers.require();
        return reversalService.reject(id, body != null ? body.note() : null, user);
    }

    @PostMapping("/receipt-reversals/{id}/cancel")
    @PreAuthorize("hasAuthority('" + ReversalPermissions.COLLECTION_REVERSAL_REQUEST + "')")
    public ReversalRow cancel(@PathVariable Long id) {
        CurrentUser user = CurrentUsers.require();
        return reversalService.cancel(id, user);
    }

    private <T> void validate(T body) {
        Set<ConstraintViolation<T>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}

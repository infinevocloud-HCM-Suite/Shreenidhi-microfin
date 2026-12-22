package com.shreenidhi.microfin.ledger.foreclosure.api;

import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.ledger.domain.ForeclosureStatus;
import com.shreenidhi.microfin.ledger.foreclosure.ForeclosurePermissions;
import com.shreenidhi.microfin.ledger.foreclosure.ForeclosureQueryService;
import com.shreenidhi.microfin.ledger.foreclosure.ForeclosureService;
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

/** REST endpoints for loan foreclosure preview, maker-checker workflow, and settlement (T-12 §7). */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ForeclosureController {

    private final ForeclosureService foreclosureService;
    private final ForeclosureQueryService foreclosureQueryService;
    private final Validator validator;

    @GetMapping("/loans/{loanId}/foreclosure/preview")
    @PreAuthorize("hasAnyAuthority('"
        + ForeclosurePermissions.FORECLOSURE_REQUEST + "', '"
        + ForeclosurePermissions.FORECLOSURE_APPROVE + "')")
    public ForeclosurePreviewResponse preview(@PathVariable Long loanId) {
        CurrentUser user = CurrentUsers.require();
        return foreclosureService.preview(loanId, user);
    }

    @GetMapping("/loans/{loanId}/foreclosures")
    @PreAuthorize("hasAuthority('" + ForeclosurePermissions.FORECLOSURE_VIEW + "')")
    public List<ForeclosureResponse> listForLoan(@PathVariable Long loanId) {
        CurrentUser user = CurrentUsers.require();
        return foreclosureQueryService.forLoan(loanId, user);
    }

    @PostMapping("/loans/{loanId}/foreclosures")
    @PreAuthorize("hasAuthority('" + ForeclosurePermissions.FORECLOSURE_REQUEST + "')")
    public ResponseEntity<ForeclosureResponse> request(
        @PathVariable Long loanId,
        @RequestBody(required = false) ForeclosureRequestDto body
    ) {
        if (body == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("body", "REQUIRED", "Request body is required")));
        }
        validate(body);
        CurrentUser user = CurrentUsers.require();
        ForeclosureResponse created = foreclosureService.request(loanId, body, user);
        return ResponseEntity.created(URI.create("/api/foreclosures/" + created.id())).body(created);
    }

    @GetMapping("/foreclosures")
    @PreAuthorize("hasAuthority('" + ForeclosurePermissions.FORECLOSURE_VIEW + "')")
    public Page<ForeclosureRow> list(
        @RequestParam(required = false) String status,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        List<FieldValidationError> errors = new ArrayList<>();
        List<ForeclosureStatus> parsedStatuses = null;
        if (status != null && !status.isBlank()) {
            parsedStatuses = new ArrayList<>();
            for (String token : status.split(",")) {
                String cleaned = token.trim().toUpperCase();
                if (cleaned.isEmpty()) {
                    continue;
                }
                try {
                    parsedStatuses.add(ForeclosureStatus.valueOf(cleaned));
                } catch (IllegalArgumentException ex) {
                    errors.add(new FieldValidationError("status", "INVALID", "Invalid status: " + token));
                }
            }
            if (parsedStatuses.isEmpty() && errors.isEmpty()) {
                parsedStatuses = null;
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
        return foreclosureQueryService.list(parsedStatuses, PageRequest.of(page, size), user);
    }

    @GetMapping("/foreclosures/{id}")
    @PreAuthorize("hasAuthority('" + ForeclosurePermissions.FORECLOSURE_VIEW + "')")
    public ForeclosureResponse detail(@PathVariable Long id) {
        CurrentUser user = CurrentUsers.require();
        return foreclosureQueryService.detail(id, user);
    }

    @PostMapping("/foreclosures/{id}/approve")
    @PreAuthorize("hasAuthority('" + ForeclosurePermissions.FORECLOSURE_APPROVE + "')")
    public ForeclosureResponse approve(
        @PathVariable Long id,
        @RequestBody(required = false) ForeclosureApproveDto body
    ) {
        if (body == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("body", "REQUIRED", "Request body is required")));
        }
        validate(body);
        CurrentUser user = CurrentUsers.require();
        return foreclosureService.approve(id, body, user);
    }

    @PostMapping("/foreclosures/{id}/reject")
    @PreAuthorize("hasAuthority('" + ForeclosurePermissions.FORECLOSURE_APPROVE + "')")
    public ForeclosureResponse reject(
        @PathVariable Long id,
        @RequestBody(required = false) ForeclosureRejectDto body
    ) {
        CurrentUser user = CurrentUsers.require();
        return foreclosureService.reject(id, body, user);
    }

    @PostMapping("/foreclosures/{id}/withdraw")
    @PreAuthorize("hasAuthority('" + ForeclosurePermissions.FORECLOSURE_REQUEST + "')")
    public ForeclosureResponse withdraw(@PathVariable Long id) {
        CurrentUser user = CurrentUsers.require();
        return foreclosureService.withdraw(id, user);
    }

    @PostMapping("/foreclosures/{id}/settle")
    @PreAuthorize("hasAuthority('" + ForeclosurePermissions.FORECLOSURE_SETTLE + "')")
    public ResponseEntity<SettlementResponse> settle(
        @PathVariable Long id,
        @RequestBody(required = false) ForeclosureSettleDto body
    ) {
        if (body == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("body", "REQUIRED", "Request body is required")));
        }
        validate(body);
        CurrentUser user = CurrentUsers.require();
        SettlementResponse response = foreclosureService.settle(id, body, user);
        if (response.receipt().replayed()) {
            return ResponseEntity.ok(response);
        }
        return ResponseEntity.created(URI.create("/api/receipts/" + response.receipt().id())).body(response);
    }

    private <T> void validate(T body) {
        Set<ConstraintViolation<T>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}

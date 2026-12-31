package com.shreenidhi.microfin.ledger.posting.api;

import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.ReceiptMessageService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for listing and manually sending SMS/WhatsApp confirmations for a receipt (T-48 §7). */
@RestController
@RequestMapping("/api/receipts/{id}/messages")
@RequiredArgsConstructor
public class ReceiptMessageController {

    private final ReceiptMessageService receiptMessageService;
    private final Validator validator;

    @GetMapping
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_VIEW + "')")
    public List<ReceiptMessageDto> list(@PathVariable Long id) {
        CurrentUser user = CurrentUsers.require();
        return receiptMessageService.list(user.loanType(), id, user);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_RECEIPT_SEND + "')")
    public ResponseEntity<ReceiptMessageDto> send(
        @PathVariable Long id,
        @RequestBody SendReceiptMessageRequest body
    ) {
        Set<ConstraintViolation<SendReceiptMessageRequest>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        CurrentUser user = CurrentUsers.require();
        ReceiptMessageDto dto = receiptMessageService.send(user.loanType(), id, body, user);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(dto);
    }
}

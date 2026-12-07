package com.shreenidhi.microfin.common.web;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Test-scope controller used to verify CurrentUser, request ids, validation, and RFC 9457 error handling. */
@RestController
@RequestMapping("/api/test")
public class TestEchoController {

    @GetMapping("/me")
    @PreAuthorize("hasAuthority('test.me')")
    public MeResponse me() {
        CurrentUser user = CurrentUsers.require();
        return new MeResponse(user.userId(), user.loanType(), user.branchIds());
    }

    @PostMapping("/validate")
    @PreAuthorize("hasAuthority('test.validate')")
    public ValidateRequest validate(@Valid @RequestBody ValidateRequest request) {
        return request;
    }

    @GetMapping("/boom/{kind}")
    @PreAuthorize("hasAuthority('test.boom')")
    public void boom(@PathVariable String kind) {
        switch (kind) {
            case "rule" -> throw new RuleViolationException("RECEIPT_BACKDATED_TOO_FAR", "Receipt date too old");
            case "unauthenticated" -> throw new UnauthenticatedException("Session missing");
            case "forbidden" -> throw new ForbiddenException("Missing scope");
            case "denied" -> throw new AccessDeniedException("Denied");
            case "not-found" -> throw new NotFoundException("Loan", 42L);
            case "conflict" -> throw new ConflictException("Duplicate request id");
            case "data-integrity" -> throw new DataIntegrityViolationException("Duplicate entry 'x' for key 'uk_x'");
            case "runtime" -> throw new IllegalStateException("Sensitive SQL SELECT * FROM user_login");
            default -> throw new IllegalArgumentException("Unknown kind: " + kind);
        }
    }

    public record MeResponse(Long userId, LoanType loanType, Set<Long> branchIds) {
    }

    public record ValidateRequest(
        @NotNull BigDecimal amount,
        @NotBlank String reference,
        List<@Valid GuarantorInput> guarantors
    ) {
    }

    public record GuarantorInput(@NotBlank String phone) {
    }
}


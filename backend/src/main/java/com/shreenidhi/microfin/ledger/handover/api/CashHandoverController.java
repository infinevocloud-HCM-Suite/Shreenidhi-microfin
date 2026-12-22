package com.shreenidhi.microfin.ledger.handover.api;

import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import com.shreenidhi.microfin.ledger.handover.CashHandoverPermissions;
import com.shreenidhi.microfin.ledger.handover.CashHandoverQueryService;
import com.shreenidhi.microfin.ledger.handover.CashHandoverService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for agent cash handovers, branch confirmations, shortfalls, and history (T-37). */
@RestController
@RequestMapping("/api/cash-handovers")
@RequiredArgsConstructor
public class CashHandoverController {

    private final CashHandoverService cashHandoverService;
    private final CashHandoverQueryService cashHandoverQueryService;
    private final Validator validator;

    @GetMapping("/me")
    @PreAuthorize("hasAuthority('" + CashHandoverPermissions.CASH_HANDOVER_VIEW + "')")
    public MyCashResponse me() {
        CurrentUser user = CurrentUsers.require();
        return cashHandoverQueryService.mine(user.loanType(), user);
    }

    @PutMapping("/me/declaration")
    @PreAuthorize("hasAuthority('" + CashHandoverPermissions.CASH_HANDOVER_SUBMIT + "')")
    public HandoverRow declare(@RequestBody(required = false) DeclareRequest request) {
        DeclareRequest body = request != null ? request : new DeclareRequest(null, null, null);
        validateBody(body);
        CurrentUser user = CurrentUsers.require();
        return cashHandoverService.declare(user.loanType(), body, user);
    }

    @GetMapping("/today")
    @PreAuthorize("hasAuthority('" + CashHandoverPermissions.CASH_HANDOVER_VIEW + "')")
    public List<AgentTodayRow> today(@RequestParam(required = false) Long branchId) {
        CurrentUser user = CurrentUsers.require();
        return cashHandoverQueryService.today(user.loanType(), branchId, user);
    }

    @PostMapping("/confirm")
    @PreAuthorize("hasAuthority('" + CashHandoverPermissions.CASH_HANDOVER_CONFIRM + "')")
    public HandoverRow confirm(@RequestBody(required = false) ConfirmRequest request) {
        ConfirmRequest body = request != null ? request : new ConfirmRequest(null, null, null, null, null);
        validateBody(body);
        CurrentUser user = CurrentUsers.require();
        return cashHandoverService.confirm(user.loanType(), body, user);
    }

    @GetMapping("/shortfalls")
    @PreAuthorize("hasAuthority('" + CashHandoverPermissions.CASH_HANDOVER_VIEW + "')")
    public List<ShortfallRow> shortfalls(@RequestParam(required = false) Long branchId) {
        CurrentUser user = CurrentUsers.require();
        return cashHandoverQueryService.shortfalls(user.loanType(), branchId, user);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + CashHandoverPermissions.CASH_HANDOVER_VIEW + "')")
    public Page<HandoverRow> history(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) HandoverStatus status,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long agentUserId,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        CurrentUser user = CurrentUsers.require();
        return cashHandoverQueryService.history(
            user.loanType(), from, to, status, branchId, agentUserId, page, size, user);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + CashHandoverPermissions.CASH_HANDOVER_VIEW + "')")
    public HandoverDetail detail(@PathVariable Long id) {
        CurrentUser user = CurrentUsers.require();
        return cashHandoverQueryService.detail(user.loanType(), id, user);
    }

    private <T> void validateBody(T body) {
        Set<ConstraintViolation<T>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}

package com.shreenidhi.microfin.ledger.penalty.api;

import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.ledger.penalty.PenaltyPermissions;
import com.shreenidhi.microfin.ledger.penalty.PenaltyQueryService;
import com.shreenidhi.microfin.ledger.penalty.PenaltyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for listing a loan's penalties and waiving an open penalty. */
@RestController
@RequestMapping("/api/loans/{loanId}/penalties")
@RequiredArgsConstructor
public class PenaltyController {

    private final PenaltyQueryService penaltyQueryService;
    private final PenaltyService penaltyService;

    @GetMapping
    @PreAuthorize("hasAuthority('" + PenaltyPermissions.PENALTY_VIEW + "')")
    public PenaltyListResponse list(
        @PathVariable Long loanId,
        @RequestParam(name = "status", defaultValue = "ALL") PenaltyFilter status
    ) {
        CurrentUser user = CurrentUsers.require();
        return penaltyQueryService.list(user.loanType(), loanId, status, user);
    }

    @PostMapping("/{chargeId}/waive")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + PenaltyPermissions.PENALTY_WAIVE + "')")
    public WaiverResponse waive(
        @PathVariable Long loanId,
        @PathVariable Long chargeId,
        @Valid @RequestBody WaiveRequestDto request
    ) {
        CurrentUser user = CurrentUsers.require();
        return penaltyService.waive(user.loanType(), loanId, chargeId, request, user);
    }
}

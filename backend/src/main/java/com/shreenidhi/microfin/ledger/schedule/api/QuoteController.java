package com.shreenidhi.microfin.ledger.schedule.api;

import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.ledger.schedule.LoanPermissions;
import com.shreenidhi.microfin.ledger.schedule.ScheduleService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Exposes loan EMI quote calculation endpoints guarded by {@code loan.quote}. */
@RestController
@RequestMapping("/api/loans")
@RequiredArgsConstructor
public class QuoteController {

    private final ScheduleService scheduleService;
    private final Validator validator;

    @PostMapping("/quote")
    @PreAuthorize("hasAuthority('" + LoanPermissions.LOAN_QUOTE + "')")
    public QuoteResponse quote(@RequestBody QuoteRequestDto req) {
        Set<ConstraintViolation<QuoteRequestDto>> violations = validator.validate(req);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        return scheduleService.preview(req, CurrentUsers.require());
    }
}

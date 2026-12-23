package com.shreenidhi.microfin.ledger.accounts.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.util.List;

/** Filter dropdown options returned by {@code GET /api/loans/filter-options}. */
public record LoanFilterOptionsDto(
    List<ProductOption> products,
    List<LoanStatus> statuses
) {

    /** Active or inactive product option belonging to the current workspace. */
    public record ProductOption(Long id, String name, boolean active) {
    }
}

package com.shreenidhi.microfin.ledger.accounts;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** Validated filter + sort request parameters shared by list and export queries. */
public record LoanAccountFilter(
    String q,
    Long branchId,
    List<String> rawStatuses,
    Long productId,
    LocalDate disbursedFrom,
    LocalDate disbursedTo,
    LocalDate closedFrom,
    LocalDate closedTo,
    String sort
) {

    /** Parsed + validated filter criteria ready for JPA Specification execution. */
    record Validated(
        String q,
        Long branchId,
        Set<LoanStatus> statuses,
        Long productId,
        LocalDate disbursedFrom,
        LocalDate disbursedTo,
        LocalDate closedFrom,
        LocalDate closedTo,
        SortSpec sort
    ) {
    }

    record SortSpec(String property, boolean ascending) {
    }
}

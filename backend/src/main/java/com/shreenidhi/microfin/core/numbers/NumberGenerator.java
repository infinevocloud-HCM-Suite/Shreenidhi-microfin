package com.shreenidhi.microfin.core.numbers;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import java.time.LocalDate;

/** Generates gap-free, branch- and financial-year-scoped display numbers. */
public interface NumberGenerator {

    /**
     * Reserves and returns the next sequence number formatted as {@code <branchCode>/<fy>/<00001>}.
     * Must execute inside an active caller transaction so number increments roll back on failure.
     */
    String next(NumberKind kind, LoanType loanType, Long branchId, LocalDate on);

    /** Returns the financial-year code (e.g. {@code "25-26"}) for {@code on}. */
    static String fyCode(LocalDate on) {
        return FinancialYears.fyCode(on);
    }
}

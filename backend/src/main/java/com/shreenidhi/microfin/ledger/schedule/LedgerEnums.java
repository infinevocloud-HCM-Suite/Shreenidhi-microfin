package com.shreenidhi.microfin.ledger.schedule;

import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;

/** Bridges core product API enums to their ledger domain counterparts (KNOWN_GAPS #19). */
public final class LedgerEnums {

    private LedgerEnums() {
    }

    /** Maps core product rate basis to ledger rate basis. */
    public static RateBasis of(com.shreenidhi.microfin.core.products.api.RateBasis basis) {
        if (basis == null) {
            return null;
        }
        return switch (basis) {
            case MONTHLY -> RateBasis.MONTHLY;
            case ANNUAL -> RateBasis.ANNUAL;
        };
    }

    /** Maps core product interest method to ledger interest method. */
    public static InterestMethod of(com.shreenidhi.microfin.core.products.api.InterestMethod method) {
        if (method == null) {
            return null;
        }
        return switch (method) {
            case FLAT -> InterestMethod.FLAT;
        };
    }

    /** Maps core product repayment frequency to ledger repayment frequency. */
    public static RepaymentFrequency of(com.shreenidhi.microfin.core.products.api.RepaymentFrequency frequency) {
        if (frequency == null) {
            return null;
        }
        return switch (frequency) {
            case DAILY -> RepaymentFrequency.DAILY;
            case WEEKLY -> RepaymentFrequency.WEEKLY;
            case FORTNIGHTLY -> RepaymentFrequency.FORTNIGHTLY;
            case MONTHLY -> RepaymentFrequency.MONTHLY;
        };
    }
}

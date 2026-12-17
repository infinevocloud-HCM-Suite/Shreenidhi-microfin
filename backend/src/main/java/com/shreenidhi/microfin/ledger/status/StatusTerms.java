package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;

/** Overdue and NPA day thresholds read from the loan's product. */
public record StatusTerms(int overdueAfterDays, int npaAfterDays) {

    public static StatusTerms of(ProductTerms terms) {
        return new StatusTerms(terms.overdueAfterDays(), terms.npaAfterDays());
    }
}

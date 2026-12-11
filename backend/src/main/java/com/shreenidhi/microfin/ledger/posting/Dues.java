package com.shreenidhi.microfin.ledger.posting;

import java.math.BigDecimal;
import java.util.List;

/** Pure due and collectible summary for a loan as of a date. */
public record Dues(
    BigDecimal instalmentDue,
    BigDecimal instalmentOutstanding,
    BigDecimal chargesDue,
    BigDecimal totalDue,
    BigDecimal maxCollectible,
    List<InstalmentBalance> instalments,
    List<ChargeBalance> charges
) {
}

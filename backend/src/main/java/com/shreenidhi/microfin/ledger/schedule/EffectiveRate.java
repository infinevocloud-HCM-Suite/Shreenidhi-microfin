package com.shreenidhi.microfin.ledger.schedule;

import com.shreenidhi.microfin.ledger.schedule.api.RateBasis;
import com.shreenidhi.microfin.ledger.schedule.api.RateSource;
import java.math.BigDecimal;

/** Resolved interest rate, basis, and whether it came from the product or an authorised override. */
public record EffectiveRate(BigDecimal rate, RateBasis basis, RateSource source) {
}

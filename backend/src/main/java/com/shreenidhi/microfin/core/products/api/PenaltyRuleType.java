package com.shreenidhi.microfin.core.products.api;

/** Penalty calculation rule type configured per loan product. */
public enum PenaltyRuleType {
    MONTHLY_FLAT,
    PER_MISSED_INSTALMENT,
    PER_DAY_SLAB,
    NONE
}

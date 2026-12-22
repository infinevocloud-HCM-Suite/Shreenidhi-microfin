package com.shreenidhi.microfin.ledger.penalty;

import java.util.List;

/** Output of {@link PenaltyPlanner} for one loan on one run date. */
public record PenaltyPlan(List<PlannedCharge> charges) {
    public PenaltyPlan {
        charges = charges == null ? List.of() : List.copyOf(charges);
    }

    public static PenaltyPlan empty() {
        return new PenaltyPlan(List.of());
    }
}

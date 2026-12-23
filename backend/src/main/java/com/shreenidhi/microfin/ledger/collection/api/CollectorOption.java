package com.shreenidhi.microfin.ledger.collection.api;

/** Collector/holder filter option matching the frontend {@code CollectorOption} contract (T-20 rule 3). */
public record CollectorOption(
    Long id,
    String label
) {
}

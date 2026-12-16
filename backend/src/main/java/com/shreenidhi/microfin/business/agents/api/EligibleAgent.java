package com.shreenidhi.microfin.business.agents.api;

/** Eligible field agent option for assignment/move dialogs. */
public record EligibleAgent(
    Long userId,
    String name,
    long heldCount
) {
}

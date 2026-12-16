package com.shreenidhi.microfin.business.agents.api;

import java.util.List;

/** Result of a batch assign, move, or remove operation. */
public record BatchResult(
    int processed,
    List<Long> notAssignedLoanIds
) {
}

package com.shreenidhi.microfin.business.agents.api;

import java.util.List;

/** Left-pane agent summary row with scoped held and temporary counts. */
public record AgentSummary(
    Long userId,
    String name,
    List<String> branchNames,
    long heldCount,
    long temporaryCount
) {
}

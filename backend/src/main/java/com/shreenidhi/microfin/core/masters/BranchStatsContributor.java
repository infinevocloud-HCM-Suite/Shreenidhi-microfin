package com.shreenidhi.microfin.core.masters;

import java.util.Collection;
import java.util.Map;

/**
 * Extension hook implemented by loan modules to contribute open loan counts (ACTIVE, OVERDUE, NPA)
 * per branch without importing loan schemas from {@code core} (T-23 rule 23).
 */
public interface BranchStatsContributor {

    /** Returns open loan counts keyed by branch id for the requested branches. */
    Map<Long, Long> openLoans(Collection<Long> branchIds);
}

package com.shreenidhi.microfin.core.masters.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.util.List;

/** Active states, regions, and workspace-matching branches for pickers ({@code GET /api/locations/options}). */
public record LocationOptions(
    List<Option> states,
    List<RegionOption> regions,
    List<BranchOption> branches
) {

    public record Option(Long id, String code, String name) {
    }

    public record RegionOption(Long id, String code, String name, Long stateId) {
    }

    public record BranchOption(Long id, String code, String name, Long regionId, RoleLoanType branchType) {
    }
}

package com.shreenidhi.microfin.core.masters.api;

import com.shreenidhi.microfin.common.security.DataScope;
import java.util.List;

/** Response payload for {@code GET /api/me/branches}: effective filter scope and sorted active branches. */
public record MyBranchesResponse(
    DataScope scope,
    List<LocationOptions.BranchOption> branches
) {
}

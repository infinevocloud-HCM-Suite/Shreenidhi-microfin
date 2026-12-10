package com.shreenidhi.microfin.core.auth.api;

import com.shreenidhi.microfin.common.LoanType;

/** Request payload for {@code PUT /api/auth/default-workspace}; {@code null} clears the saved default. */
public record DefaultWorkspaceRequest(LoanType choice) {
}

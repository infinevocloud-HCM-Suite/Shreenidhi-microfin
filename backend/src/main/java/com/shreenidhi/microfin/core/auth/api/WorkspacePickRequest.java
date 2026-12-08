package com.shreenidhi.microfin.core.auth.api;

import com.shreenidhi.microfin.common.LoanType;
import jakarta.validation.constraints.NotNull;

/** Workspace selection payload (`POST /api/auth/workspace`). Uses {@code choice} per T-03 rule 12. */
public record WorkspacePickRequest(@NotNull LoanType choice) {
}

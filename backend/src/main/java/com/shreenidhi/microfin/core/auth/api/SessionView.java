package com.shreenidhi.microfin.core.auth.api;

import com.shreenidhi.microfin.common.LoanType;
import java.time.OffsetDateTime;
import java.util.List;

/** Issued session snapshot returned by login, workspace pick, and password change. */
public record SessionView(
    String accessToken,
    OffsetDateTime expiresAt,
    SessionUser user,
    LoanType workspace,
    List<String> actions,
    boolean mustResetPassword
) {
    /** Compact user identity summary inside {@link SessionView}. */
    public record SessionUser(
        Long id,
        String username,
        String displayName,
        List<LoanType> workspaces,
        List<Long> branchIds
    ) {
    }
}

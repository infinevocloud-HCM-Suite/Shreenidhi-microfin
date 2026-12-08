package com.shreenidhi.microfin.common.security.token;

/** Authentication stage encoded in the JWT {@code st} claim. */
public enum TokenStage {
    /** Forced password change: only account view, change-password, and logout are granted. */
    PWD,
    /** Workspace pick: password verified, user has multiple workspaces and has not chosen one yet. */
    WS,
    /** Full session bound to a chosen workspace and resolved role/branch grants. */
    FULL
}

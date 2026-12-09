package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.core.auth.api.SessionView;

/** Outcome returned by {@link LoginService#attempt} so lockout/audit writes commit before throwing. */
public sealed interface LoginOutcome permits
    LoginOutcome.Success,
    LoginOutcome.BadCredentials,
    LoginOutcome.Locked,
    LoginOutcome.NoAccess {

    /** Authentication succeeded and produced a session (PWD, WS, or FULL stage). */
    record Success(SessionView session) implements LoginOutcome {
    }

    /** Unknown login id, inactive login/user, system user, or wrong password. */
    record BadCredentials() implements LoginOutcome {
    }

    /** Account is locked or just crossed the failure limit. */
    record Locked() implements LoginOutcome {
    }

    /** Credentials matched, but the user holds no active role. */
    record NoAccess() implements LoginOutcome {
    }
}

package com.shreenidhi.microfin.core.auth;

/** Client channel declaring idle-timeout policy on login and password change (T-04 rule 4). */
public enum ClientKind {
    WEB,
    APP;

    /** Parses the {@code X-Client} header: only exact {@code APP} selects APP; everything else falls back to WEB. */
    public static ClientKind from(String header) {
        return "APP".equals(header) ? APP : WEB;
    }
}

package com.shreenidhi.microfin.core.accounts.api;

/** Read-only view of a chart-of-accounts row. */
public record AccountView(
    Long id,
    String code,
    String name,
    AccountType type,
    boolean active
) {
}

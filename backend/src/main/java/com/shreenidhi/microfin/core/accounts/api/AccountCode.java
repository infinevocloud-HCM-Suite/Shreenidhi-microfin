package com.shreenidhi.microfin.core.accounts.api;

import java.util.Arrays;

/** Canonical chart-of-accounts codes seeded in {@code sn_core.ledger_account} (V12). */
public enum AccountCode {
    CASH_IN_HAND("1010"),
    BANK("1020"),
    LOAN_RECEIVABLE("1100"),
    PENALTY_RECEIVABLE("1120"),
    FEE_RECEIVABLE("1130"),
    UNEARNED_INTEREST("2100"),
    GST_PAYABLE("2200"),
    SUSPENSE("2900"),
    INTEREST_INCOME("4010"),
    PENALTY_INCOME("4020"),
    FEE_INCOME("4030"),
    WRITE_OFF_EXPENSE("5010"),
    CASH_AT_BRANCH("1030");

    private final String code;

    AccountCode(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static AccountCode fromCode(String code) {
        return Arrays.stream(values())
            .filter(v -> v.code.equals(code))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unknown ledger account code: " + code));
    }
}

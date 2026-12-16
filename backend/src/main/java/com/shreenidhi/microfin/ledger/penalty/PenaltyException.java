package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.common.error.RuleViolationException;

/** Domain rule violation raised during penalty evaluation or waiver. */
public class PenaltyException extends RuleViolationException {

    public static final String PENALTY_NOT_OPEN = "PENALTY_NOT_OPEN";
    public static final String WAIVE_LIMIT_EXCEEDED = "WAIVE_LIMIT_EXCEEDED";
    public static final String WAIVE_REASON_REQUIRED = "WAIVE_REASON_REQUIRED";
    public static final String LOAN_NOT_OPEN = "LOAN_NOT_OPEN";
    public static final String NOT_A_PENALTY = "NOT_A_PENALTY";

    public PenaltyException(String code, String detail) {
        super(code, detail);
    }
}

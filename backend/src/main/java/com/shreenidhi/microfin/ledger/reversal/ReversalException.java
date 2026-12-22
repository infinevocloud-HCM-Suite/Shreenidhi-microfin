package com.shreenidhi.microfin.ledger.reversal;

import com.shreenidhi.microfin.common.error.RuleViolationException;

/** Validation (400) errors for receipt reversal requests and decisions (T-38 §6). */
public class ReversalException extends RuleViolationException {

    public ReversalException(String code, String detail) {
        super(code, detail);
    }
}

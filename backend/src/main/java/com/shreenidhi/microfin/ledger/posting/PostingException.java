package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.error.RuleViolationException;

/** Domain rule violation raised while validating or posting a collection receipt. */
public class PostingException extends RuleViolationException {

    public PostingException(String code, String detail) {
        super(code, detail);
    }
}

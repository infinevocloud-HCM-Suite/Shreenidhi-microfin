package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.error.ApiException;
import org.springframework.http.HttpStatus;

/** Domain exception raised for loan status and write-off rule violations. */
public class LoanStatusException extends ApiException {

    public static final String LOAN_NOT_OPEN = "LOAN_NOT_OPEN";
    public static final String NOTHING_OWED = "NOTHING_OWED";
    public static final String WRITE_OFF_COMMENT_REQUIRED = "WRITE_OFF_COMMENT_REQUIRED";
    public static final String WRITE_OFF_AMOUNT_CHANGED = "WRITE_OFF_AMOUNT_CHANGED";

    public LoanStatusException(HttpStatus status, String code, String detail) {
        super(status, code, detail);
    }

    public static LoanStatusException loanNotOpen(Long loanId) {
        return new LoanStatusException(
            HttpStatus.CONFLICT,
            LOAN_NOT_OPEN,
            "Loan " + loanId + " is not open"
        );
    }

    public static LoanStatusException nothingOwed(Long loanId) {
        return new LoanStatusException(
            HttpStatus.CONFLICT,
            NOTHING_OWED,
            "Loan " + loanId + " has zero outstanding balance"
        );
    }

    public static LoanStatusException commentRequired() {
        return new LoanStatusException(
            HttpStatus.BAD_REQUEST,
            WRITE_OFF_COMMENT_REQUIRED,
            "Write-off comment must be 10 to 500 characters"
        );
    }

    public static LoanStatusException amountChanged(String newTotal) {
        return new LoanStatusException(
            HttpStatus.CONFLICT,
            WRITE_OFF_AMOUNT_CHANGED,
            "Write-off amount changed; current total is " + newTotal
        );
    }
}

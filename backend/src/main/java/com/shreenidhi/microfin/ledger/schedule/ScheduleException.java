package com.shreenidhi.microfin.ledger.schedule;

import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.util.List;

/** Business-rule failure thrown by schedule calculation or quote validation. */
public class ScheduleException extends RuleViolationException {

    public static final String INTEREST_METHOD_UNSUPPORTED = "INTEREST_METHOD_UNSUPPORTED";
    public static final String WHOLE_RUPEES = "WHOLE_RUPEES";
    public static final String AMOUNT_OUT_OF_RANGE = "AMOUNT_OUT_OF_RANGE";
    public static final String TENURE_NOT_ALLOWED = "TENURE_NOT_ALLOWED";
    public static final String FREQUENCY_NOT_ALLOWED = "FREQUENCY_NOT_ALLOWED";
    public static final String DATE_IN_FUTURE = "DATE_IN_FUTURE";
    public static final String FIRST_DUE_INVALID = "FIRST_DUE_INVALID";
    public static final String RATE_OUT_OF_RANGE = "RATE_OUT_OF_RANGE";
    public static final String RATE_REQUIRED = "RATE_REQUIRED";
    public static final String PRODUCT_RATE_LOCKED = "PRODUCT_RATE_LOCKED";
    public static final String SCHEDULE_EMPTY = "SCHEDULE_EMPTY";
    public static final String SCHEDULE_TOO_SMALL = "SCHEDULE_TOO_SMALL";

    public ScheduleException(String code, String detail) {
        super(code, detail);
    }

    public ScheduleException(String code, String field, String detail) {
        super(code, detail, List.of(new FieldValidationError(field, code, detail)));
    }
}

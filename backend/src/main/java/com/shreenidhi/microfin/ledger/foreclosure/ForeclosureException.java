package com.shreenidhi.microfin.ledger.foreclosure;

import com.shreenidhi.microfin.common.error.ApiException;
import java.math.BigDecimal;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** Domain exception raised for foreclosure workflow and rule violations (T-12 §7). */
public class ForeclosureException extends ApiException {

    public static final String LOAN_NOT_OPEN = "LOAN_NOT_OPEN";
    public static final String NOTHING_OWED = "NOTHING_OWED";
    public static final String FORECLOSURE_ALREADY_OPEN = "FORECLOSURE_ALREADY_OPEN";
    public static final String FORECLOSURE_AMOUNT_CHANGED = "FORECLOSURE_AMOUNT_CHANGED";
    public static final String FORECLOSURE_SELF_APPROVAL = "FORECLOSURE_SELF_APPROVAL";
    public static final String FORECLOSURE_NOT_PENDING = "FORECLOSURE_NOT_PENDING";
    public static final String REBATE_OUT_OF_RANGE = "REBATE_OUT_OF_RANGE";
    public static final String OVERRIDE_REASON_REQUIRED = "OVERRIDE_REASON_REQUIRED";
    public static final String DECISION_NOTE_REQUIRED = "DECISION_NOTE_REQUIRED";
    public static final String FORECLOSURE_NOT_APPROVED = "FORECLOSURE_NOT_APPROVED";
    public static final String FORECLOSURE_APPROVAL_EXPIRED = "FORECLOSURE_APPROVAL_EXPIRED";
    public static final String SETTLEMENT_AMOUNT_MISMATCH = "SETTLEMENT_AMOUNT_MISMATCH";

    private final Map<String, Object> properties;

    public ForeclosureException(HttpStatus status, String code, String detail) {
        this(status, code, detail, Map.of());
    }

    public ForeclosureException(HttpStatus status, String code, String detail, Map<String, Object> properties) {
        super(status, code, detail);
        this.properties = Map.copyOf(properties);
    }

    @Override
    public Map<String, Object> getProperties() {
        return properties;
    }

    public static ForeclosureException loanNotOpen(Long loanId) {
        return new ForeclosureException(HttpStatus.CONFLICT, LOAN_NOT_OPEN, "Loan " + loanId + " is not open");
    }

    public static ForeclosureException nothingOwed(Long loanId) {
        return new ForeclosureException(
            HttpStatus.CONFLICT, NOTHING_OWED, "Loan " + loanId + " has zero outstanding balance");
    }

    public static ForeclosureException alreadyOpen(Long loanId) {
        return new ForeclosureException(
            HttpStatus.CONFLICT, FORECLOSURE_ALREADY_OPEN, "An open foreclosure already exists for loan " + loanId);
    }

    public static ForeclosureException amountChanged(Object currentPreview) {
        return new ForeclosureException(
            HttpStatus.CONFLICT,
            FORECLOSURE_AMOUNT_CHANGED,
            "Foreclosure figures have changed; refresh and confirm the updated settlement amount",
            Map.of("current", currentPreview)
        );
    }

    public static ForeclosureException selfApproval() {
        return new ForeclosureException(
            HttpStatus.FORBIDDEN,
            FORECLOSURE_SELF_APPROVAL,
            "Self-approval is allowed only when holding both request and approve with scope ALL");
    }

    public static ForeclosureException notPending(String status) {
        return new ForeclosureException(
            HttpStatus.CONFLICT, FORECLOSURE_NOT_PENDING, "Foreclosure is " + status + " and cannot be decided");
    }

    public static ForeclosureException rebateOutOfRange(BigDecimal rebateCap) {
        return new ForeclosureException(
            HttpStatus.BAD_REQUEST,
            REBATE_OUT_OF_RANGE,
            "Rebate must be between 0.00 and " + rebateCap,
            Map.of("rebateCap", rebateCap)
        );
    }

    public static ForeclosureException overrideReasonRequired() {
        return new ForeclosureException(
            HttpStatus.BAD_REQUEST,
            OVERRIDE_REASON_REQUIRED,
            "Override reason must be 10 to 500 characters when overriding rebate");
    }

    public static ForeclosureException decisionNoteRequired() {
        return new ForeclosureException(
            HttpStatus.BAD_REQUEST,
            DECISION_NOTE_REQUIRED,
            "Decision note must be 10 to 500 characters");
    }

    public static ForeclosureException notApproved(String status) {
        return new ForeclosureException(
            HttpStatus.CONFLICT, FORECLOSURE_NOT_APPROVED, "Foreclosure is " + status + ", expected APPROVED");
    }

    public static ForeclosureException approvalExpired() {
        return new ForeclosureException(
            HttpStatus.CONFLICT,
            FORECLOSURE_APPROVAL_EXPIRED,
            "Foreclosure approval has expired; re-approve for today before settling");
    }

    public static ForeclosureException settlementAmountMismatch(BigDecimal expectedSettlement) {
        return new ForeclosureException(
            HttpStatus.BAD_REQUEST,
            SETTLEMENT_AMOUNT_MISMATCH,
            "Settlement amount must equal " + expectedSettlement,
            Map.of("expectedSettlement", expectedSettlement)
        );
    }
}

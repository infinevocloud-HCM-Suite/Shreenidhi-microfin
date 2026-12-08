package com.shreenidhi.microfin.core.pipeline;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Objects;

/** Identifies a loan application within its loan-type schema. */
public record StageRef(LoanType loanType, Long applicationId) {

    public StageRef {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(applicationId, "applicationId must not be null");
    }
}

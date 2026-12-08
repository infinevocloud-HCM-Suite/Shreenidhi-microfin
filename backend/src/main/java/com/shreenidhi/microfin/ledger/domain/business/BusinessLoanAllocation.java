package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Business-loan row in {@code sn_business.loan_allocation}. */
@Entity
@Table(catalog = "sn_business", name = "loan_allocation")
public class BusinessLoanAllocation extends LoanAllocationBase {
}

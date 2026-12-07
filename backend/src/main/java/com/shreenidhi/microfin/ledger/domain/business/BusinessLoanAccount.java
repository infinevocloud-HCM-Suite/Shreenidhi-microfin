package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Business-loan row in {@code sn_business.loan_account}. */
@Entity
@Table(catalog = "sn_business", name = "loan_account")
public class BusinessLoanAccount extends LoanAccountBase {
}

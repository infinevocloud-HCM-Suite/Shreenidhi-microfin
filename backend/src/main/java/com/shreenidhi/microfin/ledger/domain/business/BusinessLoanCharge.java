package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Business-loan row in {@code sn_business.loan_charge}. */
@Entity
@Table(catalog = "sn_business", name = "loan_charge")
public class BusinessLoanCharge extends LoanChargeBase {
}

package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Business-loan row in {@code sn_business.loan_installment}. */
@Entity
@Table(catalog = "sn_business", name = "loan_installment")
public class BusinessLoanInstallment extends LoanInstallmentBase {
}

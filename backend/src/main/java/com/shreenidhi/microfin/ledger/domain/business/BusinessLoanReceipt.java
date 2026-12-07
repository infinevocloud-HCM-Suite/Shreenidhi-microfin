package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Business-loan row in {@code sn_business.loan_receipt}. */
@Entity
@Table(catalog = "sn_business", name = "loan_receipt")
public class BusinessLoanReceipt extends LoanReceiptBase {
}

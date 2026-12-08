package com.shreenidhi.microfin.ledger.domain.group;

import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Group-loan row in {@code sn_group.loan_receipt}. */
@Entity
@Table(catalog = "sn_group", name = "loan_receipt")
public class GroupLoanReceipt extends LoanReceiptBase {
}

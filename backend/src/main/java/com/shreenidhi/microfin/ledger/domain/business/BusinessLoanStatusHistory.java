package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.LoanStatusHistoryBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Business-loan row in {@code sn_business.loan_status_history}. */
@Entity
@Table(catalog = "sn_business", name = "loan_status_history")
public class BusinessLoanStatusHistory extends LoanStatusHistoryBase {
}

package com.shreenidhi.microfin.ledger.domain.group;

import com.shreenidhi.microfin.ledger.domain.LoanStatusHistoryBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Group-loan row in {@code sn_group.loan_status_history}. */
@Entity
@Table(catalog = "sn_group", name = "loan_status_history")
public class GroupLoanStatusHistory extends LoanStatusHistoryBase {
}

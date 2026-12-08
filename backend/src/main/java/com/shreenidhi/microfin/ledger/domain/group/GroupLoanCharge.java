package com.shreenidhi.microfin.ledger.domain.group;

import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Group-loan row in {@code sn_group.loan_charge}. */
@Entity
@Table(catalog = "sn_group", name = "loan_charge")
public class GroupLoanCharge extends LoanChargeBase {
}

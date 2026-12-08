package com.shreenidhi.microfin.ledger.domain.group;

import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Group-loan row in {@code sn_group.loan_allocation}. */
@Entity
@Table(catalog = "sn_group", name = "loan_allocation")
public class GroupLoanAllocation extends LoanAllocationBase {
}

package com.shreenidhi.microfin.ledger.domain.group;

import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Group-loan row in {@code sn_group.loan_installment}. */
@Entity
@Table(catalog = "sn_group", name = "loan_installment")
public class GroupLoanInstallment extends LoanInstallmentBase {
}

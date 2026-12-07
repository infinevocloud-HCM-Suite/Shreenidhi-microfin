package com.shreenidhi.microfin.ledger.domain.group;

import com.shreenidhi.microfin.ledger.domain.CashHandoverBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Group-loan row in {@code sn_group.cash_handover}. */
@Entity
@Table(catalog = "sn_group", name = "cash_handover")
public class GroupCashHandover extends CashHandoverBase {
}

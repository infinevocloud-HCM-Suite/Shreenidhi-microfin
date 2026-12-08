package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.CashHandoverBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Business-loan row in {@code sn_business.cash_handover}. */
@Entity
@Table(catalog = "sn_business", name = "cash_handover")
public class BusinessCashHandover extends CashHandoverBase {
}

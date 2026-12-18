package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.ReversalRequestBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Business-loan row in {@code sn_business.receipt_reversal_request}. */
@Entity
@Table(catalog = "sn_business", name = "receipt_reversal_request")
public class BusinessReversalRequest extends ReversalRequestBase {
}

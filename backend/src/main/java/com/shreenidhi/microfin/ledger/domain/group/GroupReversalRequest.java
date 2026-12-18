package com.shreenidhi.microfin.ledger.domain.group;

import com.shreenidhi.microfin.ledger.domain.ReversalRequestBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Group-loan row in {@code sn_group.receipt_reversal_request}. */
@Entity
@Table(catalog = "sn_group", name = "receipt_reversal_request")
public class GroupReversalRequest extends ReversalRequestBase {
}

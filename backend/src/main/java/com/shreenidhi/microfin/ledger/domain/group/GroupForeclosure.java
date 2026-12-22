package com.shreenidhi.microfin.ledger.domain.group;

import com.shreenidhi.microfin.ledger.domain.ForeclosureBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Group-loan row in {@code sn_group.foreclosure}. */
@Entity
@Table(catalog = "sn_group", name = "foreclosure")
public class GroupForeclosure extends ForeclosureBase {
}

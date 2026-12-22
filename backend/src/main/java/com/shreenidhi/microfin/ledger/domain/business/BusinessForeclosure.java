package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.ForeclosureBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Business-loan row in {@code sn_business.foreclosure}. */
@Entity
@Table(catalog = "sn_business", name = "foreclosure")
public class BusinessForeclosure extends ForeclosureBase {
}

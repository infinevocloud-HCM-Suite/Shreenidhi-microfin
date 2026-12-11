package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.JournalLineBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Business-loan row in {@code sn_business.journal_line}. */
@Entity
@Table(catalog = "sn_business", name = "journal_line")
public class BusinessJournalLine extends JournalLineBase {
}

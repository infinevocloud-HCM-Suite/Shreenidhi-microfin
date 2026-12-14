package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.JournalEntryBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Business-loan row in {@code sn_business.journal_entry}. */
@Entity
@Table(catalog = "sn_business", name = "journal_entry")
public class BusinessJournalEntry extends JournalEntryBase {
}

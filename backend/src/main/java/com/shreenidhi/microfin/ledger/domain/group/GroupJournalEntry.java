package com.shreenidhi.microfin.ledger.domain.group;

import com.shreenidhi.microfin.ledger.domain.JournalEntryBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Group-loan row in {@code sn_group.journal_entry}. */
@Entity
@Table(catalog = "sn_group", name = "journal_entry")
public class GroupJournalEntry extends JournalEntryBase {
}

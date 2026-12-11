package com.shreenidhi.microfin.ledger.domain.group;

import com.shreenidhi.microfin.ledger.domain.JournalLineBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Group-loan row in {@code sn_group.journal_line}. */
@Entity
@Table(catalog = "sn_group", name = "journal_line")
public class GroupJournalLine extends JournalLineBase {
}

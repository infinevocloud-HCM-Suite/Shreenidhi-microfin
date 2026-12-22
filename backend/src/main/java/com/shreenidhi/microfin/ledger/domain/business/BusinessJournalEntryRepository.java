package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.JournalEntryRepository;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link BusinessJournalEntry}. */
public interface BusinessJournalEntryRepository extends JournalEntryRepository<BusinessJournalEntry> {

    @Override
    @Query("""
        SELECT l.accountId AS accountId, l.direction AS direction, SUM(l.amount) AS total
        FROM BusinessJournalLine l
        JOIN BusinessJournalEntry e ON e.id = l.entryId
        WHERE e.entryDate <= :asOf
        GROUP BY l.accountId, l.direction
        """)
    List<AccountDirectionTotal> trialBalance(@Param("asOf") LocalDate asOf);

    @Override
    @Query("""
        SELECT l.accountId AS accountId, l.direction AS direction, SUM(l.amount) AS total
        FROM BusinessJournalLine l
        JOIN BusinessJournalEntry e ON e.id = l.entryId
        WHERE e.loanId = :loanId
        GROUP BY l.accountId, l.direction
        """)
    List<AccountDirectionTotal> loanTotals(@Param("loanId") Long loanId);
}

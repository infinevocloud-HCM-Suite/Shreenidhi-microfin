package com.shreenidhi.microfin.ledger.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

/** Shared repository contract for {@code journal_entry} across both loan schemas. */
@NoRepositoryBean
public interface JournalEntryRepository<T extends JournalEntryBase> extends JpaRepository<T, Long> {

    Optional<T> findBySourceTableAndSourceIdAndEntryType(
        String sourceTable,
        Long sourceId,
        JournalEntryType entryType);

    List<AccountDirectionTotal> trialBalance(@Param("asOf") LocalDate asOf);

    List<AccountDirectionTotal> loanTotals(@Param("loanId") Long loanId);

    /** Aggregated posted debit/credit totals per account up to a date. */
    interface AccountDirectionTotal {

        Long getAccountId();

        Direction getDirection();

        BigDecimal getTotal();
    }
}

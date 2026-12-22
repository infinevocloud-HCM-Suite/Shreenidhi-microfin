package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.JournalLineRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link BusinessJournalLine}. */
public interface BusinessJournalLineRepository extends JournalLineRepository<BusinessJournalLine> {

    @Override
    @Query("""
        SELECT COALESCE(SUM(CASE
            WHEN l.direction = com.shreenidhi.microfin.ledger.domain.Direction.DEBIT THEN l.amount
            ELSE -l.amount END), 0)
        FROM BusinessJournalLine l
        JOIN BusinessJournalEntry e ON e.id = l.entryId
        WHERE l.accountId = :accountId
          AND l.agentUserId = :agentUserId
          AND e.entryDate <= :asOf
        """)
    BigDecimal cashInHand(
        @Param("accountId") Long accountId,
        @Param("agentUserId") Long agentUserId,
        @Param("asOf") LocalDate asOf);

    @Override
    @Query("""
        SELECT COALESCE(SUM(CASE
            WHEN l.direction = com.shreenidhi.microfin.ledger.domain.Direction.DEBIT THEN l.amount
            ELSE -l.amount END), 0)
        FROM BusinessJournalLine l
        JOIN BusinessJournalEntry e ON e.id = l.entryId
        WHERE l.accountId = :accountId
          AND l.agentUserId = :agentUserId
          AND e.entryDate = :date
        """)
    BigDecimal cashOnDate(
        @Param("accountId") Long accountId,
        @Param("agentUserId") Long agentUserId,
        @Param("date") LocalDate date);

    @Override
    @Query("""
        SELECT l.agentUserId AS agentUserId,
               SUM(CASE
                   WHEN l.direction = com.shreenidhi.microfin.ledger.domain.Direction.DEBIT THEN l.amount
                   ELSE -l.amount END) AS balance
        FROM BusinessJournalLine l
        JOIN BusinessJournalEntry e ON e.id = l.entryId
        WHERE l.accountId = :accountId
          AND l.agentUserId IS NOT NULL
          AND e.entryDate <= :asOf
        GROUP BY l.agentUserId
        HAVING SUM(CASE
            WHEN l.direction = com.shreenidhi.microfin.ledger.domain.Direction.DEBIT THEN l.amount
            ELSE -l.amount END) <> 0
        """)
    List<AgentBalance> cashInHandByAgent(
        @Param("accountId") Long accountId,
        @Param("asOf") LocalDate asOf);

    @Override
    @Query("""
        SELECT l.agentUserId AS agentUserId,
               SUM(CASE
                   WHEN l.direction = com.shreenidhi.microfin.ledger.domain.Direction.DEBIT THEN l.amount
                   ELSE -l.amount END) AS balance
        FROM BusinessJournalLine l
        JOIN BusinessJournalEntry e ON e.id = l.entryId
        WHERE l.accountId = :accountId
          AND l.agentUserId IS NOT NULL
          AND e.entryDate = :date
        GROUP BY l.agentUserId
        HAVING SUM(CASE
            WHEN l.direction = com.shreenidhi.microfin.ledger.domain.Direction.DEBIT THEN l.amount
            ELSE -l.amount END) <> 0
        """)
    List<AgentBalance> cashOnDateByAgent(
        @Param("accountId") Long accountId,
        @Param("date") LocalDate date);
}

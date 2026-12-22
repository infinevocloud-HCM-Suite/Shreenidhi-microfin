package com.shreenidhi.microfin.ledger.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

/** Shared repository contract for {@code journal_line} across both loan schemas. */
@NoRepositoryBean
public interface JournalLineRepository<T extends JournalLineBase> extends JpaRepository<T, Long> {

    List<T> findByEntryIdOrderByLineNoAsc(Long entryId);

    BigDecimal cashInHand(
        @Param("accountId") Long accountId,
        @Param("agentUserId") Long agentUserId,
        @Param("asOf") LocalDate asOf);

    BigDecimal cashOnDate(
        @Param("accountId") Long accountId,
        @Param("agentUserId") Long agentUserId,
        @Param("date") LocalDate date);

    List<AgentBalance> cashInHandByAgent(
        @Param("accountId") Long accountId,
        @Param("asOf") LocalDate asOf);

    List<AgentBalance> cashOnDateByAgent(
        @Param("accountId") Long accountId,
        @Param("date") LocalDate date);

    /** Aggregated non-zero cash-in-hand balance for one agent as of a date. */
    interface AgentBalance {

        Long getAgentUserId();

        BigDecimal getBalance();
    }
}

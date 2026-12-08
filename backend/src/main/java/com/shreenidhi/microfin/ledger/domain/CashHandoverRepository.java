package com.shreenidhi.microfin.ledger.domain;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

/** Shared repository contract for {@code cash_handover} across both loan schemas. */
@NoRepositoryBean
public interface CashHandoverRepository<T extends CashHandoverBase> extends JpaRepository<T, Long> {

    Optional<T> findByAgentUserIdAndHandoverDate(Long agentUserId, LocalDate handoverDate);
}

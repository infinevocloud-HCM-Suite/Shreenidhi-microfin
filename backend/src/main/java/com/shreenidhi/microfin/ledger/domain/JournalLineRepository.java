package com.shreenidhi.microfin.ledger.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

/** Shared repository contract for {@code journal_line} across both loan schemas. */
@NoRepositoryBean
public interface JournalLineRepository<T extends JournalLineBase> extends JpaRepository<T, Long> {

    List<T> findByEntryIdOrderByLineNoAsc(Long entryId);
}

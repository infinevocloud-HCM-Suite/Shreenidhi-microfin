package com.shreenidhi.microfin.core.accounts.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link LedgerAccount}. */
public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, Long> {

    List<LedgerAccount> findAllByOrderByCodeAsc();
}

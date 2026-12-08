package com.shreenidhi.microfin.core.pipeline.domain;

import com.shreenidhi.microfin.common.LoanType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link Stage}. */
public interface StageRepository extends JpaRepository<Stage, Long> {

    List<Stage> findByLoanTypeOrderBySortOrderAsc(LoanType loanType);

    Optional<Stage> findByLoanTypeAndCode(LoanType loanType, String code);
}

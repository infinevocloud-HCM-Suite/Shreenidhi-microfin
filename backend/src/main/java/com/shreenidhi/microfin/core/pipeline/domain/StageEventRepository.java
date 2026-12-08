package com.shreenidhi.microfin.core.pipeline.domain;

import com.shreenidhi.microfin.common.LoanType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Insert-only repository for {@link StageEvent} (no update or delete queries). */
public interface StageEventRepository extends JpaRepository<StageEvent, Long> {

    List<StageEvent> findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType loanType, Long applicationId);

    @Query("SELECT MAX(e.seq) FROM StageEvent e WHERE e.loanType = :loanType AND e.applicationId = :applicationId")
    Optional<Integer> maxSeq(@Param("loanType") LoanType loanType, @Param("applicationId") Long applicationId);
}

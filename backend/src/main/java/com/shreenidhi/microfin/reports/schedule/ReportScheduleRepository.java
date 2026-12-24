package com.shreenidhi.microfin.reports.schedule;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.reports.ReportCode;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link ReportSchedule} ({@code sn_core.report_schedule}). */
public interface ReportScheduleRepository extends JpaRepository<ReportSchedule, Long> {

    Optional<ReportSchedule> findByIdAndLoanType(Long id, LoanType loanType);

    @Query("""
        select count(s) > 0 from ReportSchedule s
         where s.reportCode = :reportCode
           and s.loanType = :loanType
           and s.branchKey = :branchKey
           and (:excludeId is null or s.id <> :excludeId)
        """)
    boolean existsDuplicate(
        @Param("reportCode") ReportCode reportCode,
        @Param("loanType") LoanType loanType,
        @Param("branchKey") long branchKey,
        @Param("excludeId") Long excludeId);

    @Query("""
        select s from ReportSchedule s
         where s.loanType = :loanType
           and (:branchId is null or s.branchId = :branchId)
           and (:filterBranches = false or s.branchId in :allowedBranchIds)
           and (:active is null or s.active = :active)
         order by s.reportCode asc, s.branchKey asc, s.id asc
        """)
    List<ReportSchedule> listFiltered(
        @Param("loanType") LoanType loanType,
        @Param("branchId") Long branchId,
        @Param("filterBranches") boolean filterBranches,
        @Param("allowedBranchIds") Collection<Long> allowedBranchIds,
        @Param("active") Boolean active);

    @Query("""
        select s from ReportSchedule s
         where s.active = true
           and s.nextRunAt <= :now
         order by s.nextRunAt asc, s.id asc
        """)
    List<ReportSchedule> findDue(@Param("now") LocalDateTime now);
}


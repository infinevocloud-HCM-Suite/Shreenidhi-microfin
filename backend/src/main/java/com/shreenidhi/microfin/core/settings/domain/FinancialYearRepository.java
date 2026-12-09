package com.shreenidhi.microfin.core.settings.domain;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link FinancialYear}. */
public interface FinancialYearRepository extends JpaRepository<FinancialYear, Long> {

    List<FinancialYear> findAllByOrderByStartDateDesc();

    Optional<FinancialYear> findByCurrentYearTrue();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from FinancialYear f where f.currentYear = true")
    Optional<FinancialYear> findCurrentForUpdate();

    boolean existsByCode(String code);

    @Query("select count(f) > 0 from FinancialYear f where f.startDate <= :endDate and f.endDate >= :startDate")
    boolean existsOverlapping(@Param("startDate") LocalDate startDate, @Param("endDate") LocalDate endDate);
}

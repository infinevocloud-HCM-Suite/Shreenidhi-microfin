package com.shreenidhi.microfin.core.products.domain;

import com.shreenidhi.microfin.common.LoanType;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link LoanProduct} and its owned configuration children. */
public interface LoanProductRepository extends JpaRepository<LoanProduct, Long> {

    List<LoanProduct> findByLoanTypeOrderByNameAsc(LoanType loanType);

    List<LoanProduct> findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType loanType);

    Optional<LoanProduct> findByIdAndLoanType(Long id, LoanType loanType);

    boolean existsByCode(String code);

    boolean existsByCodeAndIdNot(String code, Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from LoanProduct p where p.loanType = :loanType and p.isDefault = true")
    Optional<LoanProduct> findDefaultForUpdate(@Param("loanType") LoanType loanType);

    @Query("""
        select p from LoanProduct p
        where p.loanType = :loanType and p.active = true and p.effectiveFrom <= :today
        order by p.isDefault desc, p.name asc
        """)
    List<LoanProduct> findOffered(@Param("loanType") LoanType loanType, @Param("today") LocalDate today);
}

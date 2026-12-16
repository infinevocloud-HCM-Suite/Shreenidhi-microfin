package com.shreenidhi.microfin.core.masters.domain;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link Branch}. */
public interface BranchRepository extends JpaRepository<Branch, Long>, JpaSpecificationExecutor<Branch> {

    Optional<Branch> findByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Branch b where b.id = :id")
    Optional<Branch> lockById(@Param("id") Long id);

    @Query("SELECT b FROM Branch b JOIN FETCH b.region r JOIN FETCH r.state WHERE b.id = :id")
    Optional<Branch> findByIdWithParents(@Param("id") Long id);

    List<Branch> findAllByIdIn(Collection<Long> ids);

    /** Same "active" meaning as {@link #findActiveForWorkspace}: branch, region and state all active. */
    @Query("""
        SELECT b
        FROM Branch b
        JOIN FETCH b.region r
        JOIN FETCH r.state s
        WHERE b.id IN :ids
          AND b.active = true
          AND r.active = true
          AND s.active = true
        ORDER BY b.name ASC, b.code ASC
        """)
    List<Branch> findActiveByIdIn(@Param("ids") Collection<Long> ids);

    List<Branch> findAllByActiveTrueOrderByCodeAsc();

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByRegionIdAndNameAndLoanType(Long regionId, String name, RoleLoanType loanType);

    boolean existsByRegionIdAndNameAndLoanTypeAndIdNot(Long regionId, String name, RoleLoanType loanType, Long id);

    boolean existsByReceiptPrefix(String receiptPrefix);

    boolean existsByReceiptPrefixAndIdNot(String receiptPrefix, Long id);

    boolean existsByRegionIdAndActiveTrue(Long regionId);

    @Query("""
        SELECT b.regionId AS parentId, COUNT(b.id) AS total
        FROM Branch b
        WHERE b.regionId IN :regionIds
          AND b.active = true
        GROUP BY b.regionId
        """)
    List<ActiveChildCount> countActiveByRegionIds(@Param("regionIds") Collection<Long> regionIds);

    @Query("""
        SELECT b
        FROM Branch b
        JOIN FETCH b.region r
        JOIN FETCH r.state s
        WHERE b.active = true
          AND r.active = true
          AND s.active = true
          AND b.loanType IN :loanTypes
        ORDER BY b.name ASC, b.id ASC
        """)
    List<Branch> findActiveForWorkspace(@Param("loanTypes") Collection<RoleLoanType> loanTypes);
}

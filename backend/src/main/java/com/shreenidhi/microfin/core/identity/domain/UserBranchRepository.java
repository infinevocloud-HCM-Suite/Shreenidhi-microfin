package com.shreenidhi.microfin.core.identity.domain;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link UserBranch}. */
public interface UserBranchRepository extends JpaRepository<UserBranch, Long> {

    List<UserBranch> findByUserId(Long userId);

    boolean existsByUserIdAndBranchIdIn(Long userId, Collection<Long> branchIds);

    @Query("""
        SELECT ub.branchId
        FROM UserBranch ub
        JOIN Branch b ON ub.branchId = b.id
        WHERE ub.userId = :userId
          AND b.active = true
          AND b.loanType IN :loanTypes
        """)
    Set<Long> findActiveBranchIds(@Param("userId") Long userId, @Param("loanTypes") Set<RoleLoanType> loanTypes);

    @Query("""
        SELECT b
        FROM UserBranch ub
        JOIN Branch b ON ub.branchId = b.id
        WHERE ub.userId = :userId
          AND b.active = true
          AND b.loanType IN :loanTypes
        ORDER BY b.code
        """)
    List<Branch> findActiveBranches(@Param("userId") Long userId, @Param("loanTypes") Set<RoleLoanType> loanTypes);

    @Query("""
        SELECT ub.userId AS userId,
               b.id AS branchId,
               b.code AS code,
               b.name AS name,
               b.loanType AS loanType,
               b.active AS active,
               ub.primaryBranch AS primaryBranch
        FROM UserBranch ub
        JOIN Branch b ON ub.branchId = b.id
        WHERE ub.userId IN :userIds
        ORDER BY ub.userId ASC, ub.primaryBranch DESC, b.code ASC
        """)
    List<UserBranchDetailRow> findBranchDetailsByUserIdIn(@Param("userIds") Collection<Long> userIds);

    /** Batched user-branch projection for user list/detail views. */
    interface UserBranchDetailRow {

        Long getUserId();

        Long getBranchId();

        String getCode();

        String getName();

        RoleLoanType getLoanType();

        boolean isActive();

        boolean isPrimaryBranch();
    }
}

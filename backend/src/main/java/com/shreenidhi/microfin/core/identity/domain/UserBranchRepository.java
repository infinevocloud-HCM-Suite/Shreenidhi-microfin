package com.shreenidhi.microfin.core.identity.domain;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.masters.domain.ActiveChildCount;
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

    @Query("""
        SELECT ub.branchId AS parentId, COUNT(DISTINCT u.id) AS total
        FROM UserBranch ub
        JOIN User u ON ub.userId = u.id
        WHERE ub.branchId IN :branchIds
          AND u.active = true
        GROUP BY ub.branchId
        """)
    List<ActiveChildCount> countActiveUsersByBranchIds(@Param("branchIds") Collection<Long> branchIds);

    @Query("""
        SELECT DISTINCT u.loginId
        FROM UserBranch ub
        JOIN User u ON ub.userId = u.id
        JOIN UserLogin ul ON u.loginId = ul.id
        WHERE ub.branchId = :branchId
          AND u.active = true
          AND ul.active = true
        """)
    List<Long> findActiveLoginIdsByBranchId(@Param("branchId") Long branchId);

    @Query("""
        SELECT COUNT(DISTINCT u.id)
        FROM UserBranch ub
        JOIN User u ON ub.userId = u.id
        WHERE ub.branchId = :branchId
          AND u.active = true
          AND NOT EXISTS (
              SELECT 1
              FROM UserRole ur
              JOIN Role r ON ur.roleId = r.id
              WHERE ur.userId = u.id
                AND r.active = true
                AND r.loanType IN :allowedRoleTypes
          )
        """)
    long countActiveUsersWithoutRoleType(
        @Param("branchId") Long branchId,
        @Param("allowedRoleTypes") Collection<RoleLoanType> allowedRoleTypes);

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

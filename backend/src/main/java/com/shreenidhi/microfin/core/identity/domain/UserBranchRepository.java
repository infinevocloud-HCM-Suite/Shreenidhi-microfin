package com.shreenidhi.microfin.core.identity.domain;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link UserBranch}. */
public interface UserBranchRepository extends JpaRepository<UserBranch, Long> {

    List<UserBranch> findByUserId(Long userId);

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
}

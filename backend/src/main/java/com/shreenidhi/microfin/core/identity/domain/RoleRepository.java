package com.shreenidhi.microfin.core.identity.domain;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link Role}. */
public interface RoleRepository extends JpaRepository<Role, Long> {

    Optional<Role> findByCode(String code);

    boolean existsByCode(String code);

    boolean existsByNameAndLoanType(String name, RoleLoanType loanType);

    boolean existsByNameAndLoanTypeAndIdNot(String name, RoleLoanType loanType, Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Role r WHERE r.id = :id")
    Optional<Role> findForUpdateById(@Param("id") Long id);

    List<Role> findAllBySystemRoleTrueAndActiveTrue();

    List<Role> findAllByActiveTrueOrderByNameAscCodeAsc();

    List<Role> findAllByIdIn(Collection<Long> ids);

    @Query("""
        SELECT r
          FROM Role r
          JOIN UserRole ur ON ur.roleId = r.id
          JOIN RolePermission rp ON rp.roleId = r.id
          JOIN Permission p ON p.id = rp.permissionId
         WHERE ur.userId = :userId
           AND r.active = true
           AND r.loanType IN :loanTypes
           AND p.code = :permissionCode
        """)
    List<Role> findActiveByUserIdHoldingPermission(
            @Param("userId") Long userId,
            @Param("permissionCode") String permissionCode,
            @Param("loanTypes") Collection<RoleLoanType> loanTypes);

    @Query("""
        SELECT r.id AS id,
               r.code AS code,
               r.name AS name,
               r.loanType AS loanType,
               r.systemRole AS systemRole,
               r.singleBranch AS singleBranch,
               r.penaltyWaiveLimit AS penaltyWaiveLimit,
               r.active AS active,
               (SELECT COUNT(DISTINCT ur.userId)
                  FROM UserRole ur
                  JOIN User u ON ur.userId = u.id
                 WHERE ur.roleId = r.id
                   AND u.active = true
                   AND u.id <> 1) AS activeUserCount,
               (SELECT COUNT(rp.id)
                  FROM RolePermission rp
                 WHERE rp.roleId = r.id) AS grantCount
          FROM Role r
         ORDER BY r.name ASC, r.code ASC, r.id ASC
        """)
    List<RoleSummaryRow> findAllWithCounts();

    /** Projection for the roles summary table without N+1 queries. */
    interface RoleSummaryRow {

        Long getId();

        String getCode();

        String getName();

        RoleLoanType getLoanType();

        boolean isSystemRole();

        boolean isSingleBranch();

        BigDecimal getPenaltyWaiveLimit();

        boolean isActive();

        long getActiveUserCount();

        long getGrantCount();
    }
}

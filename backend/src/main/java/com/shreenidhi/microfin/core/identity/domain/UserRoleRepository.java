package com.shreenidhi.microfin.core.identity.domain;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link UserRole}. */
public interface UserRoleRepository extends JpaRepository<UserRole, Long> {

    List<UserRole> findByUserId(Long userId);

    @Query("""
        SELECT r
        FROM UserRole ur
        JOIN Role r ON ur.roleId = r.id
        WHERE ur.userId = :userId
          AND r.active = true
        ORDER BY r.code
        """)
    List<Role> findActiveRolesByUserId(@Param("userId") Long userId);

    @Query("""
        SELECT r.code AS code, r.name AS name, r.loanType AS loanType
        FROM UserRole ur
        JOIN Role r ON ur.roleId = r.id
        WHERE ur.userId = :userId
          AND r.active = true
        ORDER BY r.name, r.code
        """)
    List<ActiveRoleRef> findActiveRoleRefs(@Param("userId") Long userId);

    @Query("""
        SELECT DISTINCT u.loginId
        FROM UserRole ur
        JOIN User u ON ur.userId = u.id
        JOIN UserLogin ul ON u.loginId = ul.id
        WHERE ur.roleId = :roleId
          AND u.active = true
          AND ul.active = true
          AND u.id <> 1
        """)
    List<Long> findHoldersActive(@Param("roleId") Long roleId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT ur
        FROM UserRole ur
        JOIN Role r ON ur.roleId = r.id
        WHERE r.systemRole = true
        """)
    List<UserRole> lockSystemRoleLinks();

    @Query("""
        SELECT COUNT(ur) > 0
        FROM UserRole ur
        JOIN Role r ON ur.roleId = r.id
        JOIN User u ON ur.userId = u.id
        JOIN UserLogin ul ON u.loginId = ul.id
        WHERE r.systemRole = true
          AND r.active = true
          AND u.active = true
          AND u.id <> 1
          AND ul.active = true
        """)
    boolean existsActiveSystemAdmin();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT ur
        FROM UserRole ur
        JOIN Role r ON ur.roleId = r.id
        JOIN User u ON ur.userId = u.id
        JOIN UserLogin ul ON u.loginId = ul.id
        WHERE r.systemRole = true
          AND r.active = true
          AND u.active = true
          AND u.id <> 1
          AND ul.active = true
        """)
    List<UserRole> findActiveAdminLinksForUpdate();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT ur
        FROM UserRole ur
        JOIN Role r ON ur.roleId = r.id
        JOIN User u ON ur.userId = u.id
        JOIN UserLogin ul ON u.loginId = ul.id
        WHERE r.systemRole = true
          AND r.active = true
          AND u.active = true
          AND u.id <> 1
          AND u.id <> :excludeUserId
          AND ul.active = true
        """)
    List<UserRole> findOtherActiveAdminLinksForUpdate(@Param("excludeUserId") Long excludeUserId);

    @Query("""
        SELECT ur.userId AS userId, r.id AS roleId, r.code AS code, r.name AS name, r.loanType AS loanType, r.active AS active
        FROM UserRole ur
        JOIN Role r ON ur.roleId = r.id
        WHERE ur.userId IN :userIds
        ORDER BY ur.userId ASC, r.name ASC, r.code ASC
        """)
    List<UserRoleDetailRow> findRoleDetailsByUserIdIn(@Param("userIds") Collection<Long> userIds);

    /** Active role summary projection for workspace grouping. */
    interface ActiveRoleRef {

        String getCode();

        String getName();

        RoleLoanType getLoanType();
    }

    /** Batched user-role projection for user list/detail views. */
    interface UserRoleDetailRow {

        Long getUserId();

        Long getRoleId();

        String getCode();

        String getName();

        RoleLoanType getLoanType();

        boolean isActive();
    }
}

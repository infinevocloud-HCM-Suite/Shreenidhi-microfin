package com.shreenidhi.microfin.core.identity.domain;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link UserRole}. */
public interface UserRoleRepository extends JpaRepository<UserRole, Long> {

    List<UserRole> findByUserId(Long userId);

    @Query("""
        SELECT DISTINCT r.loanType
        FROM UserRole ur
        JOIN Role r ON ur.roleId = r.id
        WHERE ur.userId = :userId
          AND r.active = true
        """)
    List<RoleLoanType> findActiveRoleLoanTypes(@Param("userId") Long userId);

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

    /** Active role summary projection for workspace grouping. */
    interface ActiveRoleRef {

        String getCode();

        String getName();

        RoleLoanType getLoanType();
    }
}

package com.shreenidhi.microfin.core.identity.domain;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link User}. */
public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {

    Optional<User> findByLoginId(Long loginId);

    boolean existsByEmployeeCode(String employeeCode);

    boolean existsByEmployeeCodeAndIdNot(String employeeCode, Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> lockById(@Param("id") Long id);

    @Query("""
        SELECT DISTINCT u
          FROM User u
          JOIN UserBranch ub ON ub.userId = u.id
          JOIN UserRole ur ON ur.userId = u.id
          JOIN Role r ON r.id = ur.roleId
          JOIN RolePermission rp ON rp.roleId = r.id
          JOIN Permission p ON p.id = rp.permissionId
         WHERE u.active = true
           AND u.id <> :systemUserId
           AND ub.branchId = :branchId
           AND r.active = true
           AND p.code = :permissionCode
           AND (r.loanType = com.shreenidhi.microfin.common.security.RoleLoanType.BOTH
                OR r.loanType = p.loanType)
         ORDER BY u.firstName ASC, u.lastName ASC, u.id ASC
        """)
    List<User> findActiveHoldersInBranch(
        @Param("permissionCode") String permissionCode,
        @Param("branchId") Long branchId,
        @Param("systemUserId") Long systemUserId);

    @Query("""
        SELECT DISTINCT u
          FROM User u
          JOIN UserBranch ub ON ub.userId = u.id
          JOIN UserRole ur ON ur.userId = u.id
          JOIN Role r ON r.id = ur.roleId
          JOIN RolePermission rp ON rp.roleId = r.id
          JOIN Permission p ON p.id = rp.permissionId
         WHERE u.active = true
           AND u.id <> :systemUserId
           AND ub.branchId = :branchId
           AND r.active = true
           AND p.code = :permissionCode
           AND r.loanType IN :roleLoanTypes
         ORDER BY u.firstName ASC, u.lastName ASC, u.id ASC
        """)
    List<User> findActiveHoldersInBranchForWorkspace(
        @Param("permissionCode") String permissionCode,
        @Param("branchId") Long branchId,
        @Param("roleLoanTypes") java.util.Collection<com.shreenidhi.microfin.common.security.RoleLoanType> roleLoanTypes,
        @Param("systemUserId") Long systemUserId);

    @Query("""
        SELECT DISTINCT ul.email
          FROM User u
          JOIN UserLogin ul ON ul.id = u.loginId
          JOIN UserRole ur ON ur.userId = u.id
          JOIN Role r ON r.id = ur.roleId
         WHERE u.active = true
           AND u.id <> :systemUserId
           AND ul.active = true
           AND ul.email IS NOT NULL
           AND TRIM(ul.email) <> ''
           AND r.code = 'ADMIN'
           AND r.active = true
         ORDER BY ul.email ASC
        """)
    List<String> findActiveAdminEmails(@Param("systemUserId") Long systemUserId);
}

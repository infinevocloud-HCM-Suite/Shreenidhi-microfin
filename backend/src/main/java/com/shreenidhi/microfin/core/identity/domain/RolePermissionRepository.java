package com.shreenidhi.microfin.core.identity.domain;

import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link RolePermission}. */
public interface RolePermissionRepository extends JpaRepository<RolePermission, Long> {

    List<RolePermission> findByRoleId(Long roleId);

    void deleteByRoleIdAndPermissionIdIn(Long roleId, Collection<Long> permissionIds);

    @Query("""
        SELECT p.code AS code, rp.scope AS scope, p.scopeApplies AS scopeApplies
        FROM UserRole ur
        JOIN Role r ON ur.roleId = r.id
        JOIN RolePermission rp ON rp.roleId = r.id
        JOIN Permission p ON rp.permissionId = p.id
        WHERE ur.userId = :userId
          AND r.active = true
          AND r.loanType IN :loanTypes
          AND p.loanType IN :loanTypes
        """)
    List<GrantRow> findGrantRows(@Param("userId") Long userId, @Param("loanTypes") Set<RoleLoanType> loanTypes);

    @Query("""
        SELECT p.code AS code, rp.scope AS scope, p.scopeApplies AS scopeApplies
        FROM RolePermission rp
        JOIN Permission p ON rp.permissionId = p.id
        WHERE rp.roleId = :roleId
        ORDER BY p.sortOrder ASC, p.code ASC
        """)
    List<GrantRow> findRoleGrantRows(@Param("roleId") Long roleId);

    @Query("""
        SELECT rp.roleId AS roleId, p.code AS code, rp.scope AS scope, p.scopeApplies AS scopeApplies
        FROM RolePermission rp
        JOIN Permission p ON rp.permissionId = p.id
        WHERE rp.roleId IN :roleIds
        ORDER BY rp.roleId ASC, p.code ASC
        """)
    List<RoleGrantRow> findRoleGrantRowsByRoleIdIn(@Param("roleIds") Collection<Long> roleIds);

    @Query("""
        SELECT p.code AS code, p.loanType AS loanType
        FROM RolePermission rp
        JOIN Permission p ON rp.permissionId = p.id
        WHERE rp.roleId = :roleId
        ORDER BY p.code
        """)
    List<PermissionLoanTypeRow> findPermissionLoanTypes(@Param("roleId") Long roleId);

    /** Projection of a single role-permission grant row before scope merging. */
    interface GrantRow {

        String getCode();

        DataScope getScope();

        boolean isScopeApplies();
    }

    /** Projection of grants keyed by {@code roleId} for batch escalation checking. */
    interface RoleGrantRow {

        Long getRoleId();

        String getCode();

        DataScope getScope();

        boolean isScopeApplies();
    }

    /** Projection of a role's granted permission code and loan type. */
    interface PermissionLoanTypeRow {

        String getCode();

        RoleLoanType getLoanType();
    }
}

package com.shreenidhi.microfin.core.menu.domain;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link RolePhoneBar}. */
public interface RolePhoneBarRepository extends JpaRepository<RolePhoneBar, Long> {

    @Query("""
        SELECT rpb.menuItemId AS menuItemId,
               rpb.slot AS slot,
               r.name AS roleName,
               r.id AS roleId
          FROM UserRole ur
          JOIN Role r ON ur.roleId = r.id
          JOIN RolePhoneBar rpb ON rpb.roleId = r.id
         WHERE ur.userId = :userId
           AND r.active = true
           AND r.loanType IN :loanTypes
         ORDER BY rpb.slot ASC, r.name ASC, r.id ASC
        """)
    List<UserPinRow> findForUser(@Param("userId") Long userId, @Param("loanTypes") Set<RoleLoanType> loanTypes);

    @Query("""
        SELECT m.itemKey
          FROM RolePhoneBar rpb
          JOIN MenuItem m ON m.id = rpb.menuItemId
         WHERE rpb.roleId = :roleId
         ORDER BY rpb.slot ASC
        """)
    List<String> findItemKeysByRoleIdOrderBySlot(@Param("roleId") Long roleId);

    List<RolePhoneBar> findByRoleIdOrderBySlot(Long roleId);

    @Modifying
    @Query("DELETE FROM RolePhoneBar r WHERE r.roleId = :roleId")
    void deleteByRoleId(@Param("roleId") Long roleId);

    /** Pinned shortcut entry across a user's active roles matching the workspace. */
    interface UserPinRow {

        Long getMenuItemId();

        byte getSlot();

        String getRoleName();

        Long getRoleId();
    }
}

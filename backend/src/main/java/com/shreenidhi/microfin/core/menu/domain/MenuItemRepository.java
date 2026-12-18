package com.shreenidhi.microfin.core.menu.domain;

import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link MenuItem}. */
public interface MenuItemRepository extends JpaRepository<MenuItem, Long> {

    @Query("""
        SELECT m.id AS id,
               m.itemKey AS key,
               m.kind AS kind,
               m.parentId AS parentId,
               m.labelKey AS labelKey,
               m.label AS label,
               m.path AS path,
               m.icon AS icon,
               p.code AS permissionCode,
               p.kind AS permissionKind,
               m.loanType AS loanType,
               m.sortOrder AS sortOrder,
               m.phoneBarAllowed AS phoneBarAllowed
          FROM MenuItem m
          LEFT JOIN m.permission p
         ORDER BY m.sortOrder ASC, m.itemKey ASC
        """)
    List<MenuItemRow> findAllWithPermissionCode();

    @Query("""
        SELECT m
          FROM MenuItem m
          LEFT JOIN FETCH m.permission
         WHERE m.itemKey IN :itemKeys
        """)
    List<MenuItem> findByItemKeyIn(@Param("itemKeys") Collection<String> itemKeys);

    /** Flat projection of {@link MenuItem} joined with its optional permission code and kind. */
    interface MenuItemRow {

        Long getId();

        String getKey();

        MenuItemKind getKind();

        Long getParentId();

        String getLabelKey();

        String getLabel();

        String getPath();

        String getIcon();

        String getPermissionCode();

        PermissionKind getPermissionKind();

        RoleLoanType getLoanType();

        int getSortOrder();

        boolean isPhoneBarAllowed();
    }
}

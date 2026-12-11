package com.shreenidhi.microfin.core.menu.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Server-managed navigation group or screen entry ({@code sn_core.menu_item}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "menu_item")
public class MenuItem extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "item_key", nullable = false, length = 60)
    private String itemKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 10)
    private MenuItemKind kind;

    @Column(name = "parent_id")
    private Long parentId;

    @Column(name = "label_key", nullable = false, length = 80)
    private String labelKey;

    @Column(name = "label", nullable = false, length = 120)
    private String label;

    @Column(name = "path", length = 120)
    private String path;

    @Column(name = "icon", nullable = false, length = 40)
    private String icon;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "permission_id")
    private Permission permission;

    @Enumerated(EnumType.STRING)
    @Column(name = "loan_type", nullable = false, length = 30)
    private RoleLoanType loanType;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    @Column(name = "phone_bar_allowed", nullable = false)
    private boolean phoneBarAllowed = true;
}

package com.shreenidhi.microfin.core.menu.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Ordered phone bottom-bar shortcut pinned to a role ({@code sn_core.role_phone_bar}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "role_phone_bar")
public class RolePhoneBar extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "role_id", nullable = false)
    private Long roleId;

    @Column(name = "menu_item_id", nullable = false)
    private Long menuItemId;

    @Column(name = "slot", nullable = false)
    private byte slot;
}

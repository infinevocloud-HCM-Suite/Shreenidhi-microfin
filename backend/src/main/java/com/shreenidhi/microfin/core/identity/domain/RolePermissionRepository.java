package com.shreenidhi.microfin.core.identity.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link RolePermission}. */
public interface RolePermissionRepository extends JpaRepository<RolePermission, Long> {

    List<RolePermission> findByRoleId(Long roleId);
}

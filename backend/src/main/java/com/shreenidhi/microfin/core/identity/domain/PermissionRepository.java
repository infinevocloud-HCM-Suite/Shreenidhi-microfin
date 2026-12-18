package com.shreenidhi.microfin.core.identity.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link Permission}. */
public interface PermissionRepository extends JpaRepository<Permission, Long> {

    Optional<Permission> findByCode(String code);

    List<Permission> findAllByOrderBySortOrderAscCodeAsc();

    List<Permission> findAllByCodeIn(Collection<String> codes);
}

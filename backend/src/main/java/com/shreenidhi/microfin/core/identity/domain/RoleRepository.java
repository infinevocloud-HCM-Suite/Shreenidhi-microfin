package com.shreenidhi.microfin.core.identity.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link Role}. */
public interface RoleRepository extends JpaRepository<Role, Long> {

    Optional<Role> findByCode(String code);

    List<Role> findAllBySystemRoleTrueAndActiveTrue();

    List<Role> findAllByIdIn(Collection<Long> ids);
}

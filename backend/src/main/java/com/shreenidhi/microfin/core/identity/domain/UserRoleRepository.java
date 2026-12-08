package com.shreenidhi.microfin.core.identity.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link UserRole}. */
public interface UserRoleRepository extends JpaRepository<UserRole, Long> {

    List<UserRole> findByUserId(Long userId);
}

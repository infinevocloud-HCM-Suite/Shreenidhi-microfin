package com.shreenidhi.microfin.core.identity.domain;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link User}. */
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByLoginId(Long loginId);
}

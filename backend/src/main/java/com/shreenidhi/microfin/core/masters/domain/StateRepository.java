package com.shreenidhi.microfin.core.masters.domain;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link State}. */
public interface StateRepository extends JpaRepository<State, Long> {

    Optional<State> findByCode(String code);
}

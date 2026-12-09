package com.shreenidhi.microfin.core.settings.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link LookupType}. */
public interface LookupTypeRepository extends JpaRepository<LookupType, Long> {

    List<LookupType> findAllByOrderByNameAsc();

    Optional<LookupType> findByCode(String code);
}

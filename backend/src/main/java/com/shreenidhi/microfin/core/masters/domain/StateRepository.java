package com.shreenidhi.microfin.core.masters.domain;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link State}. */
public interface StateRepository extends JpaRepository<State, Long>, JpaSpecificationExecutor<State> {

    Optional<State> findByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM State s WHERE s.id = :id")
    Optional<State> lockById(@Param("id") Long id);

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long id);

    List<State> findAllByActiveTrueOrderByNameAscIdAsc();
}

package com.shreenidhi.microfin.group.centres.domain;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link Centre}. */
public interface CentreRepository extends JpaRepository<Centre, Long>, JpaSpecificationExecutor<Centre> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Centre c WHERE c.id = :id")
    Optional<Centre> findByIdForUpdate(@Param("id") Long id);
}

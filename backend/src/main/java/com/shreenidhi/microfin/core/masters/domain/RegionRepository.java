package com.shreenidhi.microfin.core.masters.domain;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link Region}. */
public interface RegionRepository extends JpaRepository<Region, Long>, JpaSpecificationExecutor<Region> {

    Optional<Region> findByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Region r WHERE r.id = :id")
    Optional<Region> lockById(@Param("id") Long id);

    @Query("SELECT r FROM Region r JOIN FETCH r.state WHERE r.id = :id")
    Optional<Region> findByIdWithState(@Param("id") Long id);

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByStateIdAndName(Long stateId, String name);

    boolean existsByStateIdAndNameAndIdNot(Long stateId, String name, Long id);

    boolean existsByStateIdAndActiveTrue(Long stateId);

    @Query("""
        SELECT r.stateId AS parentId, COUNT(r.id) AS total
        FROM Region r
        WHERE r.stateId IN :stateIds
          AND r.active = true
        GROUP BY r.stateId
        """)
    List<ActiveChildCount> countActiveByStateIds(@Param("stateIds") Collection<Long> stateIds);

    @Query("""
        SELECT r
        FROM Region r
        JOIN FETCH r.state s
        WHERE r.active = true
          AND s.active = true
        ORDER BY r.name ASC, r.id ASC
        """)
    List<Region> findAllActiveWithActiveState();
}

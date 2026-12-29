package com.shreenidhi.microfin.group.centres.domain;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link CentreSizeRequest}. */
public interface CentreSizeRequestRepository
    extends JpaRepository<CentreSizeRequest, Long>, JpaSpecificationExecutor<CentreSizeRequest> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM CentreSizeRequest r WHERE r.id = :id")
    Optional<CentreSizeRequest> findByIdForUpdate(@Param("id") Long id);

    List<CentreSizeRequest> findByCentreIdOrderByRequestedAtDescIdDesc(Long centreId);

    boolean existsByCentreIdAndStatus(Long centreId, SizeRequestStatus status);
}

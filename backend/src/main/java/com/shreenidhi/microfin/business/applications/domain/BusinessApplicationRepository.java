package com.shreenidhi.microfin.business.applications.domain;

import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link BusinessApplication}. */
public interface BusinessApplicationRepository
    extends JpaRepository<BusinessApplication, Long>, JpaSpecificationExecutor<BusinessApplication> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM BusinessApplication a WHERE a.id = :id")
    Optional<BusinessApplication> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a.id FROM BusinessApplication a WHERE a.customerId = :customerId AND a.status IN :statuses")
    List<Long> findOpenIdsByCustomerIdForUpdate(
        @Param("customerId") Long customerId,
        @Param("statuses") Collection<ApplicationStatus> statuses);

    @Query("SELECT a.customerId FROM BusinessApplication a WHERE a.id = :id")
    Optional<Long> findCustomerIdById(@Param("id") Long id);

    boolean existsByCustomerIdAndStatusIn(Long customerId, Collection<ApplicationStatus> statuses);

    long countByCustomerIdAndStatusInAndIdNot(
        Long customerId, Collection<ApplicationStatus> statuses, Long excludeId);

    List<BusinessApplication> findByCustomerIdOrderByAppliedOnDescIdDesc(Long customerId);
}

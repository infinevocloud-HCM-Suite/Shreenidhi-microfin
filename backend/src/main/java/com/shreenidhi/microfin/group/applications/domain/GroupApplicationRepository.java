package com.shreenidhi.microfin.group.applications.domain;

import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link GroupApplication}. */
public interface GroupApplicationRepository
    extends JpaRepository<GroupApplication, Long>, JpaSpecificationExecutor<GroupApplication> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM GroupApplication a WHERE a.id = :id")
    Optional<GroupApplication> findByIdForUpdate(@Param("id") Long id);

    boolean existsByMemberIdAndStatusIn(Long memberId, Collection<ApplicationStatus> statuses);
}

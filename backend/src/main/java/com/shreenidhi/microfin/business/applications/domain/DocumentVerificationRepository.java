package com.shreenidhi.microfin.business.applications.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for insert-only {@code sn_business.document_verification} rounds. */
public interface DocumentVerificationRepository extends JpaRepository<DocumentVerification, Long> {

    List<DocumentVerification> findByApplicationIdOrderByRoundNoAsc(Long applicationId);

    @Query("SELECT COALESCE(MAX(d.roundNo), 0) FROM DocumentVerification d WHERE d.applicationId = :applicationId")
    int findMaxRoundNoByApplicationId(@Param("applicationId") Long applicationId);
}

package com.shreenidhi.microfin.business.applications.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link ShopVerification}. */
public interface ShopVerificationRepository extends JpaRepository<ShopVerification, Long> {

    List<ShopVerification> findByApplicationIdOrderByRoundNoAsc(Long applicationId);

    @Query("SELECT COALESCE(MAX(s.roundNo), 0) FROM ShopVerification s WHERE s.applicationId = :applicationId")
    int findMaxRoundNo(@Param("applicationId") Long applicationId);
}

package com.shreenidhi.microfin.business.applications.domain;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link Disbursement}. */
public interface DisbursementRepository extends JpaRepository<Disbursement, Long> {

    Optional<Disbursement> findByApplicationId(Long applicationId);

    boolean existsByApplicationId(Long applicationId);
}

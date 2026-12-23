package com.shreenidhi.microfin.business.applications.domain;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link ProcessingFee}. */
public interface ProcessingFeeRepository extends JpaRepository<ProcessingFee, Long> {

    Optional<ProcessingFee> findByApplicationId(Long applicationId);
}

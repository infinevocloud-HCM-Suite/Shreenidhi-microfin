package com.shreenidhi.microfin.group.applications.domain;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link GroupProcessingFee}. */
public interface GroupProcessingFeeRepository extends JpaRepository<GroupProcessingFee, Long> {

    Optional<GroupProcessingFee> findByApplicationId(Long applicationId);
}

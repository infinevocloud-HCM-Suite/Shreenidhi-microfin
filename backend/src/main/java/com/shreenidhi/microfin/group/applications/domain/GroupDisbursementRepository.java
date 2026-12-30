package com.shreenidhi.microfin.group.applications.domain;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link GroupDisbursement}. */
public interface GroupDisbursementRepository extends JpaRepository<GroupDisbursement, Long> {

    Optional<GroupDisbursement> findByApplicationId(Long applicationId);

    boolean existsByApplicationId(Long applicationId);
}

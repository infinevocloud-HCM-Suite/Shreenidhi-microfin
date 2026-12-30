package com.shreenidhi.microfin.group.applications.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link GroupTeleVerification}. */
public interface GroupTeleVerificationRepository extends JpaRepository<GroupTeleVerification, Long> {

    List<GroupTeleVerification> findByApplicationIdOrderByAttemptNoAsc(Long applicationId);

    int countByApplicationId(Long applicationId);
}

package com.shreenidhi.microfin.business.applications.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for insert-only {@code sn_business.tele_verification} call attempts. */
public interface TeleVerificationRepository extends JpaRepository<TeleVerification, Long> {

    List<TeleVerification> findByApplicationIdOrderByIdAsc(Long applicationId);
}

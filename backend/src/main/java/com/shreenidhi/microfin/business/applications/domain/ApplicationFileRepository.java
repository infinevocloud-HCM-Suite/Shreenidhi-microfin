package com.shreenidhi.microfin.business.applications.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link ApplicationFile}. */
public interface ApplicationFileRepository extends JpaRepository<ApplicationFile, Long> {

    List<ApplicationFile> findByApplicationIdAndActiveTrueOrderByUploadedAtDescIdDesc(Long applicationId);

    long countByApplicationIdAndActiveTrue(Long applicationId);

    List<ApplicationFile> findByGuarantorIdAndActiveTrue(Long guarantorId);

    Optional<ApplicationFile> findByIdAndApplicationId(Long id, Long applicationId);
}

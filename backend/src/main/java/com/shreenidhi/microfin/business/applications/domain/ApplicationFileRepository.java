package com.shreenidhi.microfin.business.applications.domain;

import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link ApplicationFile}. */
public interface ApplicationFileRepository extends JpaRepository<ApplicationFile, Long> {

    List<ApplicationFile> findByApplicationIdAndActiveTrueOrderByUploadedAtDescIdDesc(Long applicationId);

    List<ApplicationFile> findByApplicationIdAndAppliesToAndActiveTrueOrderByIdAsc(
        Long applicationId, DocumentAppliesTo appliesTo);

    long countByApplicationIdAndActiveTrue(Long applicationId);

    List<ApplicationFile> findByGuarantorIdAndActiveTrue(Long guarantorId);

    Optional<ApplicationFile> findByIdAndApplicationId(Long id, Long applicationId);
}

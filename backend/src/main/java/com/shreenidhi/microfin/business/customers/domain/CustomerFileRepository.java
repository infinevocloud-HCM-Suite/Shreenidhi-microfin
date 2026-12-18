package com.shreenidhi.microfin.business.customers.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link CustomerFile}. */
public interface CustomerFileRepository extends JpaRepository<CustomerFile, Long> {

    long countByCustomerIdAndActiveTrue(Long customerId);

    List<CustomerFile> findByCustomerIdAndActiveTrueOrderByUploadedAtDescIdDesc(Long customerId);

    List<CustomerFile> findByCustomerIdOrderByUploadedAtDescIdDesc(Long customerId);

    Optional<CustomerFile> findByIdAndCustomerId(Long id, Long customerId);
}

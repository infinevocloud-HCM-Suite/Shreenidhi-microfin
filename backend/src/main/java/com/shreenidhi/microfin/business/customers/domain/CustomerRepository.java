package com.shreenidhi.microfin.business.customers.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** Repository for {@link Customer}. */
public interface CustomerRepository extends JpaRepository<Customer, Long>, JpaSpecificationExecutor<Customer> {

    Optional<Customer> findByAadhaarNumber(String aadhaarNumber);

    Optional<Customer> findByPhoneKey(String phoneKey);

    Optional<Customer> findByPanNumber(String panNumber);

    Optional<Customer> findByPhone(String phone);

    List<Customer> findByPhoneOrderByNeedsReviewAscIdDesc(String phone);

    List<Customer> findAllByIdIn(Collection<Long> ids);
}

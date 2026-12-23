package com.shreenidhi.microfin.business.customers.domain;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link Customer}. */
public interface CustomerRepository extends JpaRepository<Customer, Long>, JpaSpecificationExecutor<Customer> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Customer c WHERE c.id = :id")
    Optional<Customer> findByIdForUpdate(@Param("id") Long id);

    Optional<Customer> findByAadhaarNumber(String aadhaarNumber);

    Optional<Customer> findByPhoneKey(String phoneKey);

    Optional<Customer> findByPanNumber(String panNumber);

    List<Customer> findByPhoneOrderByNeedsReviewAscIdDesc(String phone);

    List<Customer> findAllByIdIn(Collection<Long> ids);

    @Query("""
        SELECT c.id FROM Customer c
         WHERE c.phoneKey LIKE :prefix ESCAPE '!'
            OR c.customerNumber LIKE :prefix ESCAPE '!'
         ORDER BY c.id DESC
        """)
    List<Long> findIdsByDigitsQuery(@Param("prefix") String prefix, Pageable pageable);

    @Query("""
        SELECT c.id FROM Customer c
         WHERE LOWER(c.name) LIKE :nameContains ESCAPE '!'
            OR c.customerNumber LIKE :numberPrefix ESCAPE '!'
         ORDER BY c.id DESC
        """)
    List<Long> findIdsByTextQuery(
        @Param("nameContains") String nameContains,
        @Param("numberPrefix") String numberPrefix,
        Pageable pageable);
}

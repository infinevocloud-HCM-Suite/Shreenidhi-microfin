package com.shreenidhi.microfin.business.applications.domain;

import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/** Acquires row-level locks on {@code sn_business.guarantor_lock} in ascending Aadhaar order (spec §2 rule 13). */
@Repository
@RequiredArgsConstructor
public class GuarantorLockRepository {

    private final EntityManager entityManager;

    public void lockAadhaar(String aadhaarNumber, LocalDateTime now, Long userId) {
        entityManager.createNativeQuery(
            """
            INSERT INTO sn_business.guarantor_lock (aadhaar_number, created_at, created_by)
            VALUES (:aadhaar, :now, :userId)
            ON DUPLICATE KEY UPDATE aadhaar_number = aadhaar_number
            """)
            .setParameter("aadhaar", aadhaarNumber)
            .setParameter("now", now)
            .setParameter("userId", userId)
            .executeUpdate();
    }
}

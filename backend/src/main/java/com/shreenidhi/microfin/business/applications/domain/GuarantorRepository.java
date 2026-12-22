package com.shreenidhi.microfin.business.applications.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link Guarantor}. */
public interface GuarantorRepository extends JpaRepository<Guarantor, Long> {

    List<Guarantor> findByApplicationIdAndActiveTrueOrderBySeqNoAsc(Long applicationId);

    Optional<Guarantor> findByIdAndApplicationIdAndActiveTrue(Long id, Long applicationId);

    @Query(
        value = """
            SELECT g.id
            FROM sn_business.guarantor g
            JOIN sn_business.loan_application a ON a.id = g.application_id
            LEFT JOIN sn_business.loan_account la ON la.application_id = a.id
            WHERE g.aadhaar_number = :aadhaar
              AND g.active = 1
              AND (:excludeAppId IS NULL OR a.id <> :excludeAppId)
              AND (
                  a.status IN ('IN_PROGRESS', 'APPROVED')
                  OR (a.status = 'DISBURSED' AND la.status IN ('ACTIVE', 'OVERDUE', 'NPA'))
              )
            FOR UPDATE OF g, a
            """,
        nativeQuery = true
    )
    List<Long> findActiveGuaranteeIdsForUpdate(
        @Param("aadhaar") String aadhaar,
        @Param("excludeAppId") Long excludeAppId);

    @Query(
        value = """
            SELECT a.id AS application_id,
                   a.application_number AS application_number,
                   a.branch_id AS branch_id,
                   a.created_by AS created_by,
                   c.name AS borrower_name,
                   g.seq_no AS seq_no,
                   a.status AS status,
                   a.current_stage AS current_stage,
                   a.applied_on AS applied_on
            FROM sn_business.guarantor g
            JOIN sn_business.loan_application a ON a.id = g.application_id
            JOIN sn_business.customer c ON c.id = a.customer_id
            WHERE g.aadhaar_number = :aadhaar
              AND g.active = 1
            ORDER BY a.applied_on DESC, a.id DESC
            """,
        nativeQuery = true
    )
    List<GuaranteeProjection> findActiveGuaranteesByAadhaar(@Param("aadhaar") String aadhaar);

    interface GuaranteeProjection {
        Long getApplicationId();
        String getApplicationNumber();
        Long getBranchId();
        Long getCreatedBy();
        String getBorrowerName();
        int getSeqNo();
        String getStatus();
        String getCurrentStage();
        java.time.LocalDate getAppliedOn();
    }
}

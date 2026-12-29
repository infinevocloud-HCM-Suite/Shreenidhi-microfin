package com.shreenidhi.microfin.business.applications.domain;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for insert-only {@code sn_business.document_check} rows. */
public interface DocumentCheckRepository extends JpaRepository<DocumentCheck, Long> {

    List<DocumentCheck> findByVerificationIdInOrderByIdAsc(Collection<Long> verificationIds);
}

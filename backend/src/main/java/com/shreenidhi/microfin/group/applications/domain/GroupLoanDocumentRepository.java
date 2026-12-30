package com.shreenidhi.microfin.group.applications.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link GroupLoanDocument}. */
public interface GroupLoanDocumentRepository extends JpaRepository<GroupLoanDocument, Long> {

    List<GroupLoanDocument> findByApplicationIdOrderByIdAsc(Long applicationId);
}

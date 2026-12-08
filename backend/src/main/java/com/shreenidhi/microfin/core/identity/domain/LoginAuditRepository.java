package com.shreenidhi.microfin.core.identity.domain;

import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link LoginAudit}. */
public interface LoginAuditRepository extends JpaRepository<LoginAudit, Long> {
}

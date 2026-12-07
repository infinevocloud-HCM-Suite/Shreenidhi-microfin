package com.shreenidhi.microfin.common.persistence;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/** Enables Spring Data JPA auditing using {@link CurrentUserAuditorAware} and {@link ClockDateTimeProvider}. */
@Configuration
@EnableJpaAuditing(
    auditorAwareRef = "currentUserAuditorAware",
    dateTimeProviderRef = "clockDateTimeProvider",
    modifyOnCreate = false
)
public class JpaAuditingConfig {
}


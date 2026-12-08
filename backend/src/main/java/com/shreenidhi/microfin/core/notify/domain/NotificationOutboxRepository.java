package com.shreenidhi.microfin.core.notify.domain;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link NotificationOutbox}. */
public interface NotificationOutboxRepository extends JpaRepository<NotificationOutbox, Long> {

    List<NotificationOutbox> findByStatusAndSendAfterLessThanEqualOrderBySendAfterAsc(
        OutboxStatus status, LocalDateTime sendAfter);
}

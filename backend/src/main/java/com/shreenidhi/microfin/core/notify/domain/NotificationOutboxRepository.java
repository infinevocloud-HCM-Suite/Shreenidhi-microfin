package com.shreenidhi.microfin.core.notify.domain;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link NotificationOutbox}. */
public interface NotificationOutboxRepository extends JpaRepository<NotificationOutbox, Long> {

    List<NotificationOutbox> findByStatusAndSendAfterLessThanEqualOrderBySendAfterAsc(
        OutboxStatus status, LocalDateTime sendAfter);

    @Query(
        value = """
            SELECT * FROM sn_core.notification_outbox
             WHERE channel = 'EMAIL'
               AND status = 'PENDING'
               AND send_after <= :now
             ORDER BY send_after ASC, id ASC
             LIMIT 1
             FOR UPDATE SKIP LOCKED
            """,
        nativeQuery = true)
    Optional<NotificationOutbox> claimNextDueEmail(@Param("now") LocalDateTime now);

    @Query(
        value = """
            SELECT COUNT(*) FROM sn_core.notification_outbox
             WHERE status = 'PENDING'
               AND JSON_UNQUOTE(JSON_EXTRACT(payload_json, '$.attachment.fileKey')) = :fileKey
            """,
        nativeQuery = true)
    long countPendingByFileKey(@Param("fileKey") String fileKey);
}

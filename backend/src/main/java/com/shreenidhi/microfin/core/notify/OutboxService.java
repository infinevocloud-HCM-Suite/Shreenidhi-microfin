package com.shreenidhi.microfin.core.notify;

import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutbox;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutboxRepository;
import com.shreenidhi.microfin.core.notify.domain.OutboxStatus;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Enqueues notifications into {@code sn_core.notification_outbox} inside the caller's transaction. */
@Service
public class OutboxService {

    private final NotificationOutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OutboxService(NotificationOutboxRepository outboxRepository, ObjectMapper objectMapper, Clock clock) {
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** Enqueues a {@code PENDING} outbox row to be sent at or after {@code sendAfter} (defaults to now). */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long enqueue(
        Channel channel,
        String to,
        String templateCode,
        Object payload,
        LocalDateTime sendAfter) {
        Objects.requireNonNull(channel, "channel must not be null");
        Objects.requireNonNull(to, "to must not be null");
        Objects.requireNonNull(templateCode, "templateCode must not be null");

        Object effectivePayload = payload != null ? payload : Map.of();
        String payloadJson = (effectivePayload instanceof String s)
            ? s
            : objectMapper.writeValueAsString(effectivePayload);

        NotificationOutbox row = new NotificationOutbox();
        row.setChannel(channel);
        row.setToAddress(to);
        row.setTemplateCode(templateCode);
        row.setPayloadJson(payloadJson);
        row.setStatus(OutboxStatus.PENDING);
        row.setAttempts(0);
        row.setSendAfter(sendAfter != null ? sendAfter : AppTime.now(clock));

        return outboxRepository.save(row).getId();
    }

    /** Enqueues a {@code PENDING} outbox row eligible for immediate dispatch. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long enqueue(Channel channel, String to, String templateCode, Object payload) {
        return enqueue(channel, to, templateCode, payload, AppTime.now(clock));
    }
}

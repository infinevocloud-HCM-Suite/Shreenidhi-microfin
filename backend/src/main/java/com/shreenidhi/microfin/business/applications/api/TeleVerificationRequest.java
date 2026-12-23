package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.TeleAction;
import java.util.List;

/** Request payload for {@code POST /api/business/applications/{id}/tele-verification}. */
public record TeleVerificationRequest(
    String expectedStage,
    Long version,
    TeleAction action,
    String remarks,
    String toStage,
    List<TeleAttemptInput> attempts
) {
}

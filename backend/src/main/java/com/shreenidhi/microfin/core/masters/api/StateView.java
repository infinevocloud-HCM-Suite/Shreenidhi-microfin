package com.shreenidhi.microfin.core.masters.api;

import java.time.OffsetDateTime;

/** API representation of a state master row (T-23 §6). */
public record StateView(
    Long id,
    String code,
    String name,
    boolean active,
    long activeRegions,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt
) {
}

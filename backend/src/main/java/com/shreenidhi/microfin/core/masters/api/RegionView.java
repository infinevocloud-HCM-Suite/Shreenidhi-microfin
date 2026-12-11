package com.shreenidhi.microfin.core.masters.api;

import java.time.OffsetDateTime;

/** API representation of a region master row (T-23 §6). */
public record RegionView(
    Long id,
    String code,
    String name,
    Long stateId,
    String stateName,
    boolean stateActive,
    boolean active,
    long activeBranches,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt
) {
}

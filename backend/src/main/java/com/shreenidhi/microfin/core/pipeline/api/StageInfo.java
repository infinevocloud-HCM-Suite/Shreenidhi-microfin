package com.shreenidhi.microfin.core.pipeline.api;

/** Metadata for one active stage returned by {@code GET /api/pipeline/stages}. */
public record StageInfo(
    String code,
    String name,
    int sortOrder,
    boolean sendBackBarrier,
    String permissionCode
) {
}

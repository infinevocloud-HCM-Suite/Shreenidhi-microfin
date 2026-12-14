package com.shreenidhi.microfin.core.masters.api;

/** Filter and paging parameters for {@code GET /api/regions}. */
public record RegionListQuery(String q, Long stateId, Boolean active, int page, int size) {
}

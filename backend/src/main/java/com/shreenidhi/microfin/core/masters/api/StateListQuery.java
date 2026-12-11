package com.shreenidhi.microfin.core.masters.api;

/** Filter and paging parameters for {@code GET /api/states}. */
public record StateListQuery(String q, Boolean active, int page, int size) {
}

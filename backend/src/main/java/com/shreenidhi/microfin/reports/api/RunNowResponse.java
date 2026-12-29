package com.shreenidhi.microfin.reports.api;

/** Response returned by {@code POST /api/reports/schedules/{id}/run-now} (202 Accepted). */
public record RunNowResponse(int recipients, int rowCount) {
}

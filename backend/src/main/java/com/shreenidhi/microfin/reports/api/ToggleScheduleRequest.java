package com.shreenidhi.microfin.reports.api;

/** Request payload for toggling active state on a report schedule (T-26 rule 13). */
public record ToggleScheduleRequest(Long version) {
}

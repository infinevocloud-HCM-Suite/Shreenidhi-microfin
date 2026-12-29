package com.shreenidhi.microfin.group.centres.api;

import jakarta.validation.constraints.Size;

/** Request body to approve or reject a centre size-increase request. */
public record CentreSizeRequestDecision(@Size(max = 500) String remarks) {
}

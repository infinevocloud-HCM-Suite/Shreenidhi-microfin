package com.shreenidhi.microfin.business.customers.api;

import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import jakarta.validation.constraints.NotNull;

/** Request payload to change a customer's status with an audit reason. */
public record CustomerStatusRequest(
    @NotNull Long version,
    @NotNull CustomerStatus status,
    String reason
) {
}

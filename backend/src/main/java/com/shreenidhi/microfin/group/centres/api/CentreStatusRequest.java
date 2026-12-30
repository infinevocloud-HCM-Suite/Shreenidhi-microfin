package com.shreenidhi.microfin.group.centres.api;

import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request body to change a centre's lifecycle status. */
public record CentreStatusRequest(
    @NotNull CentreStatus status,
    @Size(max = 200) String reason
) {
}

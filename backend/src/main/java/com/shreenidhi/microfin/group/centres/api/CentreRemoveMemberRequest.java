package com.shreenidhi.microfin.group.centres.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request body to remove an active member from a centre. */
public record CentreRemoveMemberRequest(@NotBlank @Size(min = 5, max = 200) String reason) {
}

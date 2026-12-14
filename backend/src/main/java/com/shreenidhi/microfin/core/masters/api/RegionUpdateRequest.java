package com.shreenidhi.microfin.core.masters.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Request payload for updating a region; code is immutable (T-23 §6). */
public record RegionUpdateRequest(@NotBlank String name, @NotNull Long stateId) {
}

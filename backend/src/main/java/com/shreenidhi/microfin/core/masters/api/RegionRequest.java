package com.shreenidhi.microfin.core.masters.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Request payload for creating a region (T-23 §6). */
public record RegionRequest(@NotBlank String code, @NotBlank String name, @NotNull Long stateId) {
}

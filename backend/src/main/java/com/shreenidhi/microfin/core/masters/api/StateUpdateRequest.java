package com.shreenidhi.microfin.core.masters.api;

import jakarta.validation.constraints.NotBlank;

/** Request payload for updating a state; code is immutable (T-23 §6). */
public record StateUpdateRequest(@NotBlank String name) {
}

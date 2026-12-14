package com.shreenidhi.microfin.core.masters.api;

import jakarta.validation.constraints.NotBlank;

/** Request payload for creating a state (T-23 §6). */
public record StateRequest(@NotBlank String code, @NotBlank String name) {
}

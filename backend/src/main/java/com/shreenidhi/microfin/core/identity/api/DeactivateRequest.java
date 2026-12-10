package com.shreenidhi.microfin.core.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Payload for deactivating a staff user ({@code POST /api/users/{id}/deactivate}). */
public record DeactivateRequest(@NotBlank @Size(min = 3, max = 500) String reason) {
}


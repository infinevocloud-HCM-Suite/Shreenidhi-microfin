package com.shreenidhi.microfin.core.auth.api;

import com.shreenidhi.microfin.common.SupportedLanguage;
import jakarta.validation.constraints.NotNull;

/** Request payload for {@code PUT /api/auth/language}. */
public record LanguagePreferenceRequest(
    @NotNull(message = "language is required")
    SupportedLanguage language
) {
}

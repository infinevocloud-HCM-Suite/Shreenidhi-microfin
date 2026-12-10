package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.security.DataScope;
import jakarta.validation.constraints.NotBlank;

/** Permission grant entry inside role create/update payloads ({@code dataScope} null defaults to {@code ALL}). */
public record GrantRequest(@NotBlank String code, DataScope dataScope) {
}


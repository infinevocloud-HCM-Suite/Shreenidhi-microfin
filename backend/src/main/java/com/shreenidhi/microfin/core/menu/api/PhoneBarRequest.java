package com.shreenidhi.microfin.core.menu.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/** Complete ordered replacement list of menu item keys for a role's phone bottom bar. */
public record PhoneBarRequest(
    @NotNull List<@NotBlank String> itemKeys
) {
}

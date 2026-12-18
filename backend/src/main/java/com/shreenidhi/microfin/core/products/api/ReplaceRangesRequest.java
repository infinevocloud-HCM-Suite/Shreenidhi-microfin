package com.shreenidhi.microfin.core.products.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/** Payload for replacing a product's amount ranges. */
public record ReplaceRangesRequest(
    @NotNull Long version,
    @NotEmpty @Valid List<RangeDto> ranges
) {
}

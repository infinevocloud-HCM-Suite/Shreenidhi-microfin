package com.shreenidhi.microfin.core.products.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/** Payload for replacing a product's document checklist. */
public record ReplaceDocumentsRequest(
    @NotNull Long version,
    @NotNull @Valid List<DocumentDto> documents
) {
}

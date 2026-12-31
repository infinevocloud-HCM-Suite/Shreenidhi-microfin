package com.shreenidhi.microfin.group.collection.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** HTTP payload for {@code POST /api/group/centre-collections/{centreId}} (T-53). */
public record CentreCollectionRequest(
    LocalDate receiptDate,
    @Size(max = 200) String reason,
    Long collectedBy,
    BigDecimal latitude,
    BigDecimal longitude,
    @NotEmpty @Size(max = 100) @Valid List<CentreCollectionItemRequest> items
) {
}

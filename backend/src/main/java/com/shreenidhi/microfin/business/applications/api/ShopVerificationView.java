package com.shreenidhi.microfin.business.applications.api;

import java.util.List;

/** Shop verification history and shop photos for a business loan application. */
public record ShopVerificationView(
    Long applicationId,
    Long version,
    List<ShopVerificationRoundView> rounds,
    List<ApplicationFileView> shopFiles
) {
}

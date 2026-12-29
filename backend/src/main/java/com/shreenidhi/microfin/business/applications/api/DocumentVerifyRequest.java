package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.DocVerificationResult;
import java.util.List;

/** Request payload for {@code POST /api/business/applications/{id}/documents/verify}. */
public record DocumentVerifyRequest(
    String expectedStage,
    Long version,
    DocVerificationResult result,
    String remarks,
    List<DocumentCheckInput> checks
) {
}

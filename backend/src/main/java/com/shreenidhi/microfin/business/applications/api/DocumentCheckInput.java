package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.DocCheckResult;

/** One file check entry in {@link DocumentVerifyRequest}. */
public record DocumentCheckInput(
    ApplicationFileSource fileSource,
    Long fileId,
    DocCheckResult result,
    String remarks
) {
}

package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.DocCheckResult;

/** File check row inside a {@link DocumentRoundView}. */
public record DocumentCheckView(
    ApplicationFileSource fileSource,
    Long fileId,
    DocCheckResult result,
    String remarks
) {
}

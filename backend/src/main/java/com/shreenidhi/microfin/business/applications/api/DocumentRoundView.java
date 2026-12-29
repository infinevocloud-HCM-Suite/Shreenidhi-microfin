package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.DocVerificationResult;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** One historical document verification round and its file checks. */
public record DocumentRoundView(
    Long id,
    int roundNo,
    DocVerificationResult result,
    String remarks,
    Long verifiedBy,
    String verifiedByName,
    LocalDate verifiedOn,
    LocalDateTime verifiedAt,
    List<DocumentCheckView> checks
) {
}

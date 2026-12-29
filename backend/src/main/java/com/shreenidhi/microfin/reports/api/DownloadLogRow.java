package com.shreenidhi.microfin.reports.api;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.reports.ReportCode;
import com.shreenidhi.microfin.reports.log.DownloadFormat;
import java.time.LocalDateTime;
import java.util.Map;

/** Single download-log entry returned by {@code GET /api/reports/downloads}. */
public record DownloadLogRow(
    Long id,
    LocalDateTime at,
    Long userId,
    String userName,
    ReportCode reportCode,
    LoanType loanType,
    DownloadFormat format,
    Long branchId,
    String branchName,
    int rowCount,
    Map<String, Object> filters
) {
}


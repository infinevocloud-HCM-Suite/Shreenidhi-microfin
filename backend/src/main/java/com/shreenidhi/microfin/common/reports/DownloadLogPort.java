package com.shreenidhi.microfin.common.reports;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Map;

/** Port recording report runs and exports into {@code sn_core.report_download_log} without cross-module coupling. */
public interface DownloadLogPort {

    void record(
        String reportCode,
        LoanType loanType,
        String format,
        Long branchId,
        int rowCount,
        Map<String, Object> filters
    );
}


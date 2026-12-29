package com.shreenidhi.microfin.reports.api;

import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.reports.ReportPermissions;
import com.shreenidhi.microfin.reports.log.DownloadLogService;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoint for viewing immutable {@code sn_core.report_download_log} entries (T-26 §7). */
@RestController
@RequestMapping("/api/reports/downloads")
@RequiredArgsConstructor
public class DownloadLogController {

    private final DownloadLogService downloadLogService;

    @GetMapping
    @PreAuthorize("hasAuthority('" + ReportPermissions.DOWNLOAD_LOG_VIEW + "')")
    public Page<DownloadLogRow> list(
        @RequestParam(required = false) String reportCode,
        @RequestParam(required = false) String format,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return downloadLogService.list(CurrentUsers.require(), reportCode, format, from, to, page, size);
    }
}

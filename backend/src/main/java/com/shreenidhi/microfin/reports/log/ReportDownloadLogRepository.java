package com.shreenidhi.microfin.reports.log;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** Repository for insert-only {@link ReportDownloadLog} records ({@code sn_core.report_download_log}). */
public interface ReportDownloadLogRepository
    extends JpaRepository<ReportDownloadLog, Long>, JpaSpecificationExecutor<ReportDownloadLog> {
}

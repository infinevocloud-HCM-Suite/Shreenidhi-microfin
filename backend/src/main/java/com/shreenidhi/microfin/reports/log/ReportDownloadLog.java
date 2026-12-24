package com.shreenidhi.microfin.reports.log;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import com.shreenidhi.microfin.reports.ReportCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Insert-only audit record of report runs, exports, and scheduled emails ({@code sn_core.report_download_log}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "report_download_log")
public class ReportDownloadLog extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "report_code", nullable = false, length = 40)
    private ReportCode reportCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "loan_type", nullable = false, length = 30)
    private LoanType loanType;

    @Column(name = "branch_id")
    private Long branchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "format", nullable = false, length = 20)
    private DownloadFormat format;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "filters_json")
    private String filtersJson;

    @Column(name = "row_count", nullable = false)
    private int rowCount;

    @Column(name = "at", nullable = false)
    private LocalDateTime at;
}

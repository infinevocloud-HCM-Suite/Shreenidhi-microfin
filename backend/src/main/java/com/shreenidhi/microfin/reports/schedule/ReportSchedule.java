package com.shreenidhi.microfin.reports.schedule;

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
import jakarta.persistence.Version;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Scheduled email dispatch configuration ({@code sn_core.report_schedule}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "report_schedule")
public class ReportSchedule extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "report_code", nullable = false, length = 40)
    private ReportCode reportCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "loan_type", nullable = false, length = 30)
    private LoanType loanType;

    @Column(name = "branch_id")
    private Long branchId;

    @Column(name = "branch_key", insertable = false, updatable = false)
    private Long branchKey;

    @Column(name = "recipients", nullable = false, length = 1000)
    private String recipients;

    @Enumerated(EnumType.STRING)
    @Column(name = "frequency", nullable = false, length = 30)
    private ScheduleFrequency frequency;

    @Column(name = "run_time", nullable = false)
    private LocalTime runTime;

    @Column(name = "day_of_week", length = 3)
    private String dayOfWeek;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "day_of_month")
    private Integer dayOfMonth;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "filters_json")
    private String filtersJson;

    @Column(name = "last_run_at")
    private LocalDateTime lastRunAt;

    @Column(name = "next_run_at", nullable = false)
    private LocalDateTime nextRunAt;

    @Column(name = "retry_count", nullable = false)
    private int retryCount = 0;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}


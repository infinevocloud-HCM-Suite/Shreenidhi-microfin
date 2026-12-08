package com.shreenidhi.microfin.core.pipeline.domain;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.StageEventKind;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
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

/** Insert-only stage transition event ({@code sn_core.stage_event}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "stage_event")
public class StageEvent extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "loan_type", nullable = false, length = 30)
    private LoanType loanType;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "seq", nullable = false)
    private int seq;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    private StageEventKind kind;

    @Column(name = "from_stage", length = 30)
    private String fromStage;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20)
    private StageStatus fromStatus;

    @Column(name = "to_stage", nullable = false, length = 30)
    private String toStage;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20)
    private StageStatus toStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "application_status", nullable = false, length = 20)
    private ApplicationStatus applicationStatus;

    @Column(name = "at", nullable = false)
    private LocalDateTime at;

    @Column(name = "by_user_id", nullable = false)
    private Long byUserId;

    @Column(name = "remarks", length = 500)
    private String remarks;

    @Column(name = "request_id", length = 64)
    private String requestId;
}

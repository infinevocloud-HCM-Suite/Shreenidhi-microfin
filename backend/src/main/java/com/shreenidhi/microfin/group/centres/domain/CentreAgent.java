package com.shreenidhi.microfin.group.centres.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** Date-bounded collection agent assignment for a centre in {@code sn_group.centre_agent}. */
@Entity
@Table(catalog = "sn_group", name = "centre_agent")
@Getter
@Setter
public class CentreAgent extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "centre_id", nullable = false)
    private Long centreId;

    @Column(name = "agent_user_id", nullable = false)
    private Long agentUserId;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "reason", length = 200)
    private String reason;

    @Column(name = "migrated_from", length = 50, unique = true)
    private String migratedFrom;
}

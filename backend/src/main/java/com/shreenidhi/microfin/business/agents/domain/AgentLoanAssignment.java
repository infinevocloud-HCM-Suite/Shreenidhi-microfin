package com.shreenidhi.microfin.business.agents.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Agent-to-loan assignment history row in {@code sn_business.agent_loan_assignment}. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_business", name = "agent_loan_assignment")
public class AgentLoanAssignment extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "loan_id", nullable = false)
    private Long loanId;

    @Column(name = "agent_user_id", nullable = false)
    private Long agentUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    private AssignmentKind kind;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "planned_end_date")
    private LocalDate plannedEndDate;

    @Column(name = "revert_to_agent_user_id")
    private Long revertToAgentUserId;

    @Column(name = "reason", length = 200)
    private String reason;

    @Column(name = "ended_at")
    private LocalDateTime endedAt;

    @Column(name = "ended_by")
    private Long endedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason", length = 20)
    private AssignmentEndReason endReason;

    @Column(name = "open_loan_id", insertable = false, updatable = false)
    private Long openLoanId;

    @Column(name = "migrated_from", length = 50)
    private String migratedFrom;

    public boolean isOpen() {
        return endedAt == null;
    }

    /** Ends this assignment row on {@code effectiveEndDate}, clamping to {@code startDate - 1} if earlier. */
    public void close(LocalDate effectiveEndDate, Long actorUserId, LocalDateTime at, AssignmentEndReason reasonCode) {
        LocalDate minEnd = startDate.minusDays(1);
        this.endDate = effectiveEndDate.isBefore(minEnd) ? minEnd : effectiveEndDate;
        this.endedBy = actorUserId;
        this.endedAt = at;
        this.endReason = reasonCode;
    }
}

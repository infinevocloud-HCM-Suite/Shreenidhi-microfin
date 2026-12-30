package com.shreenidhi.microfin.group.centres.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** Centre membership and leader record in {@code sn_group.centre_member}. */
@Entity
@Table(catalog = "sn_group", name = "centre_member")
@Getter
@Setter
public class CentreMember extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "centre_id", nullable = false)
    private Long centreId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "is_leader", nullable = false)
    private boolean leader;

    @Column(name = "joined_on", nullable = false)
    private LocalDate joinedOn;

    @Column(name = "left_on")
    private LocalDate leftOn;

    @Column(name = "leave_reason", length = 200)
    private String leaveReason;

    @Column(name = "migrated_from", length = 50, unique = true)
    private String migratedFrom;

    @Version
    @Column(name = "version", nullable = false)
    private long version;
}

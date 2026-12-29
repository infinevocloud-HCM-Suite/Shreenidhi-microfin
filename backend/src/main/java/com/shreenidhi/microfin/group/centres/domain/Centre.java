package com.shreenidhi.microfin.group.centres.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalTime;
import lombok.Getter;
import lombok.Setter;

/** Group centre master record in {@code sn_group.centre} (schema created by T-54 V26). */
@Entity
@Table(catalog = "sn_group", name = "centre")
@Getter
@Setter
public class Centre extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "centre_number", nullable = false, length = 30, unique = true)
    private String centreNumber;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "meeting_day", nullable = false, length = 5)
    private MeetingDay meetingDay;

    @Column(name = "meeting_time")
    private LocalTime meetingTime;

    @Column(name = "meeting_place", length = 255)
    private String meetingPlace;

    @Column(name = "max_members", nullable = false)
    private int maxMembers = 10;

    @Column(name = "min_members", nullable = false)
    private int minMembers = 1;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private CentreStatus status = CentreStatus.ACTIVE;

    @Column(name = "migrated_from", length = 50, unique = true)
    private String migratedFrom;

    @Version
    @Column(name = "version", nullable = false)
    private long version;
}

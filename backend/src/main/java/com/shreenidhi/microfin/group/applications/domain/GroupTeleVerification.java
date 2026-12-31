package com.shreenidhi.microfin.group.applications.domain;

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
import lombok.Setter;

/** Insert-only group tele-verification call attempt ({@code sn_group.tele_verification}). */
@Entity
@Table(catalog = "sn_group", name = "tele_verification")
@Getter
@Setter
public class GroupTeleVerification extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "person", nullable = false, length = 20)
    private GroupTelePerson person = GroupTelePerson.MEMBER;

    @Column(name = "phone_called", length = 10, columnDefinition = "CHAR(10)")
    private String phoneCalled;

    @Column(name = "attempt_no", nullable = false)
    private int attemptNo;

    @Column(name = "call_date", nullable = false)
    private LocalDate callDate;

    @Column(name = "called_at", nullable = false)
    private LocalDateTime calledAt;

    @Column(name = "called_by", nullable = false)
    private Long calledBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "result", nullable = false, length = 20)
    private GroupTeleResult result;

    @Column(name = "next_call_on")
    private LocalDate nextCallOn;

    @Column(name = "remarks", length = 500)
    private String remarks;

    @Column(name = "migrated_from", length = 50, unique = true)
    private String migratedFrom;
}

package com.shreenidhi.microfin.core.settings.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** April–March Indian financial year definition ({@code sn_core.financial_year}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "financial_year")
public class FinancialYear extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "code", nullable = false, length = 5)
    private String code;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "current_year", nullable = false)
    private boolean currentYear;

    @Column(name = "current_marker", insertable = false, updatable = false)
    private Boolean currentMarker;
}

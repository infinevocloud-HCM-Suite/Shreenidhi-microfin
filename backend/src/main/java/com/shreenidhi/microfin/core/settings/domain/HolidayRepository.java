package com.shreenidhi.microfin.core.settings.domain;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link Holiday}. */
public interface HolidayRepository extends JpaRepository<Holiday, Long> {

    List<Holiday> findAllByOrderByHolidayDateAscStateIdAsc();

    List<Holiday> findByHolidayDateBetweenOrderByHolidayDateAscStateIdAsc(LocalDate from, LocalDate to);

    boolean existsByHolidayDateAndStateId(LocalDate holidayDate, Long stateId);

    boolean existsByHolidayDateAndStateIdIsNull(LocalDate holidayDate);
}

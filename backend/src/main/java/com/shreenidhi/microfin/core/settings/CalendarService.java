package com.shreenidhi.microfin.core.settings;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.numbers.FinancialYears;
import com.shreenidhi.microfin.core.settings.api.CreateFinancialYearRequest;
import com.shreenidhi.microfin.core.settings.api.CreateHolidayRequest;
import com.shreenidhi.microfin.core.settings.api.FinancialYearDto;
import com.shreenidhi.microfin.core.settings.api.HolidayDto;
import com.shreenidhi.microfin.core.settings.domain.FinancialYear;
import com.shreenidhi.microfin.core.settings.domain.FinancialYearRepository;
import com.shreenidhi.microfin.core.settings.domain.Holiday;
import com.shreenidhi.microfin.core.settings.domain.HolidayRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Month;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service managing non-collection holidays and Indian financial years. */
@Service
public class CalendarService {

    private final HolidayRepository holidayRepository;
    private final FinancialYearRepository financialYearRepository;
    private final StateRepository stateRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    private static final int MIN_YEAR = 2000;
    private static final int MAX_YEAR = 2100;

    public CalendarService(
        HolidayRepository holidayRepository,
        FinancialYearRepository financialYearRepository,
        StateRepository stateRepository,
        AuditLogService auditLogService,
        Clock clock
    ) {
        this.holidayRepository = holidayRepository;
        this.financialYearRepository = financialYearRepository;
        this.stateRepository = stateRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<HolidayDto> listHolidays(Integer year) {
        if (year != null && (year < MIN_YEAR || year > MAX_YEAR)) {
            throw new RuleViolationException("INVALID_YEAR", "year must be between " + MIN_YEAR + " and " + MAX_YEAR);
        }
        List<Holiday> holidays = year == null
            ? holidayRepository.findAllByOrderByHolidayDateAscStateIdAsc()
            : holidayRepository.findByHolidayDateBetweenOrderByHolidayDateAscStateIdAsc(
                LocalDate.of(year, Month.JANUARY, 1),
                LocalDate.of(year, Month.DECEMBER, 31));
        Map<Long, String> stateNames = resolveStateNames(holidays);
        return holidays.stream().map(h -> toHolidayDto(h, stateNames)).toList();
    }

    @Transactional(readOnly = true)
    public boolean isHoliday(LocalDate date, Long stateId) {
        if (holidayRepository.existsByHolidayDateAndStateIdIsNull(date)) {
            return true;
        }
        return stateId != null && holidayRepository.existsByHolidayDateAndStateId(date, stateId);
    }

    @Transactional
    public HolidayDto addHoliday(CreateHolidayRequest request) {
        String stateName = null;
        if (request.stateId() != null) {
            State state = stateRepository.findById(request.stateId())
                .orElseThrow(() -> new NotFoundException("State", request.stateId()));
            stateName = state.getName();
        }
        boolean duplicate = request.stateId() == null
            ? holidayRepository.existsByHolidayDateAndStateIdIsNull(request.date())
            : holidayRepository.existsByHolidayDateAndStateId(request.date(), request.stateId());
        if (duplicate) {
            throw new ConflictException("Holiday already exists for " + request.date());
        }

        Holiday holiday = new Holiday();
        holiday.setHolidayDate(request.date());
        holiday.setName(request.name().trim());
        holiday.setStateId(request.stateId());
        Holiday saved = holidayRepository.saveAndFlush(holiday);

        HolidayDto dto = new HolidayDto(
            saved.getId(), saved.getHolidayDate(), saved.getName(), saved.getStateId(), stateName);
        auditLogService.record(new AuditEvent(
            "sn_core", "holiday", saved.getId(), AuditAction.SETTING, null, dto, null));
        return dto;
    }

    @Transactional
    public void removeHoliday(Long id) {
        Holiday holiday = holidayRepository.findById(id)
            .orElseThrow(() -> new NotFoundException("Holiday", id));
        LocalDate today = AppTime.today(clock);
        if (!holiday.getHolidayDate().isAfter(today)) {
            throw new RuleViolationException(
                "HOLIDAY_IN_PAST", "Only future holidays can be removed (date: " + holiday.getHolidayDate() + ")");
        }
        Map<Long, String> stateNames = resolveStateNames(List.of(holiday));
        HolidayDto before = toHolidayDto(holiday, stateNames);
        auditLogService.record(new AuditEvent(
            "sn_core", "holiday", holiday.getId(), AuditAction.SETTING, before, null, null));
        holidayRepository.delete(holiday);
    }

    @Transactional(readOnly = true)
    public List<FinancialYearDto> listFinancialYears() {
        return financialYearRepository.findAllByOrderByStartDateDesc().stream()
            .map(CalendarService::toFyDto)
            .toList();
    }

    @Transactional
    public FinancialYearDto addFinancialYear(CreateFinancialYearRequest request) {
        LocalDate start = request.startDate();
        LocalDate end = request.endDate();
        if (start.getMonth() != Month.APRIL || start.getDayOfMonth() != 1
            || !end.equals(FinancialYears.end(start))
            || !request.code().equals(FinancialYears.fyCode(start))) {
            throw new RuleViolationException(
                "FY_DATES",
                "Financial year must run April 1 to March 31 and code must match " + FinancialYears.fyCode(start));
        }
        if (financialYearRepository.existsByCode(request.code())
            || financialYearRepository.existsOverlapping(start, end)) {
            throw new ConflictException("Financial year code or dates overlap an existing financial year");
        }

        FinancialYear fy = new FinancialYear();
        fy.setCode(request.code());
        fy.setStartDate(start);
        fy.setEndDate(end);
        fy.setCurrentYear(false);
        FinancialYear saved = financialYearRepository.saveAndFlush(fy);

        FinancialYearDto dto = toFyDto(saved);
        auditLogService.record(new AuditEvent(
            "sn_core", "financial_year", saved.getId(), AuditAction.SETTING, null, dto, null));
        return dto;
    }

    @Transactional
    public FinancialYearDto setCurrentFinancialYear(Long id) {
        FinancialYear target = financialYearRepository.findById(id)
            .orElseThrow(() -> new NotFoundException("FinancialYear", id));
        FinancialYearDto before = toFyDto(target);

        financialYearRepository.findCurrentForUpdate().ifPresent(existing -> {
            if (!existing.getId().equals(id)) {
                existing.setCurrentYear(false);
                financialYearRepository.saveAndFlush(existing);
            }
        });

        target.setCurrentYear(true);
        FinancialYear saved = financialYearRepository.saveAndFlush(target);
        FinancialYearDto after = toFyDto(saved);
        auditLogService.record(new AuditEvent(
            "sn_core", "financial_year", saved.getId(), AuditAction.SETTING, before, after, null));
        return after;
    }

    private Map<Long, String> resolveStateNames(List<Holiday> holidays) {
        List<Long> stateIds = holidays.stream()
            .map(Holiday::getStateId)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
        if (stateIds.isEmpty()) {
            return Map.of();
        }
        return stateRepository.findAllById(stateIds).stream()
            .collect(Collectors.toMap(State::getId, State::getName));
    }

    private static HolidayDto toHolidayDto(Holiday h, Map<Long, String> stateNames) {
        String stateName = h.getStateId() == null ? null : stateNames.get(h.getStateId());
        return new HolidayDto(h.getId(), h.getHolidayDate(), h.getName(), h.getStateId(), stateName);
    }

    private static FinancialYearDto toFyDto(FinancialYear fy) {
        return new FinancialYearDto(fy.getId(), fy.getCode(), fy.getStartDate(), fy.getEndDate(), fy.isCurrentYear());
    }
}

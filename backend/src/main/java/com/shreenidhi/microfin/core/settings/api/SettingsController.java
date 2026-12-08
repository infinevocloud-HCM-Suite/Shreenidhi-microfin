package com.shreenidhi.microfin.core.settings.api;

import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.core.settings.CalendarService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.core.settings.SettingsHistoryService;
import com.shreenidhi.microfin.core.settings.SettingsPermissions;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Administrative endpoints for app settings, holidays, financial years, lookups, and settings history. */
@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final AppSettings appSettings;
    private final CalendarService calendarService;
    private final LookupService lookupService;
    private final SettingsHistoryService settingsHistoryService;
    private final Validator validator;

    public SettingsController(
        AppSettings appSettings,
        CalendarService calendarService,
        LookupService lookupService,
        SettingsHistoryService settingsHistoryService,
        Validator validator
    ) {
        this.appSettings = appSettings;
        this.calendarService = calendarService;
        this.lookupService = lookupService;
        this.settingsHistoryService = settingsHistoryService;
        this.validator = validator;
    }

    @GetMapping("/app")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_VIEW + "')")
    public List<AppSettingDto> listAppSettings() {
        return appSettings.listAll();
    }

    @PutMapping("/app/{key}")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_APP_EDIT + "')")
    public AppSettingDto updateAppSetting(
        @PathVariable String key,
        @RequestBody UpdateAppSettingRequest request
    ) {
        validate(request);
        return appSettings.update(key, request);
    }

    @GetMapping("/holidays")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_VIEW + "')")
    public List<HolidayDto> listHolidays(@RequestParam(required = false) Integer year) {
        return calendarService.listHolidays(year);
    }

    @PostMapping("/holidays")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_CALENDAR_EDIT + "')")
    public HolidayDto addHoliday(@RequestBody CreateHolidayRequest request) {
        validate(request);
        return calendarService.addHoliday(request);
    }

    @DeleteMapping("/holidays/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_CALENDAR_EDIT + "')")
    public void removeHoliday(@PathVariable Long id) {
        calendarService.removeHoliday(id);
    }

    @GetMapping("/financial-years")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_VIEW + "')")
    public List<FinancialYearDto> listFinancialYears() {
        return calendarService.listFinancialYears();
    }

    @PostMapping("/financial-years")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_CALENDAR_EDIT + "')")
    public FinancialYearDto addFinancialYear(@RequestBody CreateFinancialYearRequest request) {
        validate(request);
        return calendarService.addFinancialYear(request);
    }

    @PutMapping("/financial-years/{id}/current")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_CALENDAR_EDIT + "')")
    public FinancialYearDto setCurrentFinancialYear(@PathVariable Long id) {
        return calendarService.setCurrentFinancialYear(id);
    }

    @GetMapping("/lookups")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_VIEW + "')")
    public List<LookupTypeDto> listLookupTypes() {
        return lookupService.listAllTypesWithValues();
    }

    @PostMapping("/lookups/{typeCode}/values")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_LOOKUP_EDIT + "')")
    public LookupValueDto addLookupValue(
        @PathVariable String typeCode,
        @RequestBody CreateLookupValueRequest request
    ) {
        validate(request);
        return lookupService.add(typeCode, request);
    }

    @PutMapping("/lookups/{typeCode}/values/{id}")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_LOOKUP_EDIT + "')")
    public LookupValueDto updateLookupValue(
        @PathVariable String typeCode,
        @PathVariable Long id,
        @RequestBody UpdateLookupValueRequest request
    ) {
        validate(request);
        return lookupService.update(typeCode, id, request);
    }

    @GetMapping("/history")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_HISTORY_VIEW + "')")
    public Page<SettingsHistoryEntry> history(
        @RequestParam(required = false) String table,
        @RequestParam(required = false) Long rowId,
        @PageableDefault(size = 20) Pageable pageable
    ) {
        return settingsHistoryService.history(table, rowId, pageable);
    }

    private <T> void validate(T payload) {
        Set<ConstraintViolation<T>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}

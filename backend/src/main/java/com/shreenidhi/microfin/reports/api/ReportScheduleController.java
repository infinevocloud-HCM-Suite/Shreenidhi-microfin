package com.shreenidhi.microfin.reports.api;

import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.reports.ReportPermissions;
import com.shreenidhi.microfin.reports.schedule.ReportScheduleService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for scheduled report management and immediate run-now (T-26 §7). */
@RestController
@RequestMapping("/api/reports/schedules")
@RequiredArgsConstructor
public class ReportScheduleController {

    private final ReportScheduleService scheduleService;

    @GetMapping
    @PreAuthorize("hasAuthority('" + ReportPermissions.SCHEDULE_VIEW + "')")
    public List<ReportScheduleDto> list(
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Boolean active
    ) {
        return scheduleService.list(CurrentUsers.require(), branchId, active);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + ReportPermissions.SCHEDULE_MANAGE + "')")
    public ReportScheduleDto create(@RequestBody ReportScheduleRequest request) {
        return scheduleService.create(CurrentUsers.require(), request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + ReportPermissions.SCHEDULE_MANAGE + "')")
    public ReportScheduleDto update(@PathVariable Long id, @RequestBody ReportScheduleRequest request) {
        return scheduleService.update(CurrentUsers.require(), id, request);
    }

    @PostMapping("/{id}/toggle")
    @PreAuthorize("hasAuthority('" + ReportPermissions.SCHEDULE_MANAGE + "')")
    public ReportScheduleDto toggle(
        @PathVariable Long id,
        @RequestBody(required = false) ToggleScheduleRequest request
    ) {
        return scheduleService.toggle(CurrentUsers.require(), id, request);
    }

    @PostMapping("/{id}/run-now")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAuthority('" + ReportPermissions.SCHEDULE_MANAGE + "')")
    public RunNowResponse runNow(@PathVariable Long id) {
        return scheduleService.runNow(CurrentUsers.require(), id);
    }
}

package com.shreenidhi.microfin.reports.api;

import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.reports.DashboardPermissions;
import com.shreenidhi.microfin.reports.query.DashboardQueryService;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only REST endpoints for the unified Home dashboard sections (T-22 §7). */
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardQueryService dashboardQueryService;

    @GetMapping("/portfolio")
    @PreAuthorize("hasAuthority('" + DashboardPermissions.PORTFOLIO_VIEW + "')")
    public PortfolioCards portfolio(@RequestParam(required = false) Long branchId) {
        return dashboardQueryService.portfolio(CurrentUsers.require(), branchId);
    }

    @GetMapping("/collection")
    @PreAuthorize("hasAuthority('" + DashboardPermissions.COLLECTION_VIEW + "')")
    public CollectionCards collection(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Long branchId
    ) {
        return dashboardQueryService.collection(CurrentUsers.require(), from, to, branchId);
    }

    @GetMapping("/pipeline")
    @PreAuthorize("hasAuthority('" + DashboardPermissions.PIPELINE_VIEW + "')")
    public PipelineCards pipeline(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Long branchId
    ) {
        return dashboardQueryService.pipeline(CurrentUsers.require(), from, to, branchId);
    }
}


package com.shreenidhi.microfin.core.masters;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.masters.api.LocationOptions;
import com.shreenidhi.microfin.core.masters.api.LocationOptions.BranchOption;
import com.shreenidhi.microfin.core.masters.api.LocationOptions.Option;
import com.shreenidhi.microfin.core.masters.api.LocationOptions.RegionOption;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only active location options for dropdown pickers, filtered by active workspace (T-23 rule 22). */
@Service
@RequiredArgsConstructor
public class LocationOptionsService {

    private final StateRepository stateRepository;
    private final RegionRepository regionRepository;
    private final BranchRepository branchRepository;

    @Transactional(readOnly = true)
    public LocationOptions options() {
        LoanType workspace = CurrentUsers.require().loanType();
        if (workspace == null) {
            throw new AccessDeniedException("No workspace selected");
        }
        Set<RoleLoanType> allowedTypes = switch (workspace) {
            case GROUP -> EnumSet.of(RoleLoanType.GROUP, RoleLoanType.BOTH);
            case BUSINESS -> EnumSet.of(RoleLoanType.BUSINESS, RoleLoanType.BOTH);
        };

        List<Option> states = stateRepository.findAllByActiveTrueOrderByNameAscIdAsc().stream()
            .map(s -> new Option(s.getId(), s.getCode(), s.getName()))
            .toList();

        List<RegionOption> regions = regionRepository.findAllActiveWithActiveState().stream()
            .map(r -> new RegionOption(r.getId(), r.getCode(), r.getName(), r.getStateId()))
            .toList();

        List<BranchOption> branches = branchRepository.findActiveForWorkspace(allowedTypes).stream()
            .map(b -> new BranchOption(b.getId(), b.getCode(), b.getName(), b.getRegionId(), b.getLoanType()))
            .toList();

        return new LocationOptions(states, regions, branches);
    }
}

package com.shreenidhi.microfin.core.masters;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only branch lookup service exposed to downstream modules such as {@code ledger}. */
@Service
@RequiredArgsConstructor
public class BranchReadService {

    private final BranchRepository branchRepository;

    @Transactional(readOnly = true)
    public Optional<String> nameOf(Long branchId) {
        if (branchId == null) {
            return Optional.empty();
        }
        return branchRepository.findById(branchId).map(Branch::getName);
    }

    @Transactional(readOnly = true)
    public Optional<String> codeOf(Long branchId) {
        if (branchId == null) {
            return Optional.empty();
        }
        return branchRepository.findById(branchId).map(Branch::getCode);
    }

    @Transactional(readOnly = true)
    public Map<Long, String> namesOf(Collection<Long> branchIds) {
        if (branchIds == null || branchIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return branchRepository.findAllByIdIn(branchIds).stream()
            .collect(Collectors.toMap(Branch::getId, Branch::getName, (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public List<Long> activeBranchIds(Collection<RoleLoanType> loanTypes) {
        return branchRepository.findAllByActiveTrueOrderByCodeAsc().stream()
            .filter(b -> loanTypes.contains(b.getLoanType()))
            .map(Branch::getId)
            .toList();
    }
}

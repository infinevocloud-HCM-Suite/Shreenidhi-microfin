package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only staff lookup service exposed to downstream modules such as {@code ledger}. */
@Service
@RequiredArgsConstructor
public class StaffReadService {

    private final UserRepository userRepository;
    private final UserBranchRepository userBranchRepository;

    @Transactional(readOnly = true)
    public boolean isActiveInBranch(Long userId, Long branchId) {
        if (userId == null || branchId == null || userId.equals(SystemUser.ID)) {
            return false;
        }
        return userRepository.findById(userId)
            .filter(User::isActive)
            .map(u -> userBranchRepository.existsByUserIdAndBranchIdIn(userId, List.of(branchId)))
            .orElse(false);
    }

    @Transactional(readOnly = true)
    public Map<Long, String> displayNames(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return userRepository.findAllById(userIds).stream()
            .collect(Collectors.toMap(User::getId, StaffReadService::formatDisplayName, (a, b) -> a));
    }

    private static String formatDisplayName(User user) {
        if (user.getLastName() == null || user.getLastName().isBlank()) {
            return user.getFirstName();
        }
        return user.getFirstName() + " " + user.getLastName();
    }
}

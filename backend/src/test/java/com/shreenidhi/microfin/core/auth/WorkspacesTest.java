package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository.ActiveRoleRef;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link Workspaces} (T-01 U5, T-05 U4). */
class WorkspacesTest {

    private final UserRoleRepository repo = mock(UserRoleRepository.class);
    private final UserRepository userRepo = mock(UserRepository.class);
    private final Workspaces workspaces = new Workspaces(repo, userRepo);

    @Test
    void computesOrderedDistinctWorkspacesFromActiveRoleLoanTypes() {
        when(repo.findActiveRoleRefs(1L)).thenReturn(List.of(ref("BIZ", "Business agent", RoleLoanType.BUSINESS)));
        assertThat(workspaces.of(1L)).containsExactly(LoanType.BUSINESS);

        when(repo.findActiveRoleRefs(2L)).thenReturn(List.of(ref("BM", "Branch manager", RoleLoanType.BOTH)));
        assertThat(workspaces.of(2L)).containsExactly(LoanType.BUSINESS, LoanType.GROUP);

        when(repo.findActiveRoleRefs(3L)).thenReturn(List.of(
            ref("FO", "Field officer", RoleLoanType.GROUP),
            ref("BIZ", "Business agent", RoleLoanType.BUSINESS)
        ));
        assertThat(workspaces.of(3L)).containsExactly(LoanType.BUSINESS, LoanType.GROUP);

        when(repo.findActiveRoleRefs(4L)).thenReturn(List.of());
        assertThat(workspaces.of(4L)).isEmpty();
    }

    @Test
    void groupsSortedRoleNamesByWorkspaceAndComputesEffectiveDefault() {
        when(repo.findActiveRoleRefs(10L)).thenReturn(List.of(
            ref("FO", "Field officer", RoleLoanType.GROUP),
            ref("BM", "Branch manager", RoleLoanType.BOTH)
        ));
        Map<LoanType, List<String>> grouped = workspaces.rolesByWorkspace(10L);
        assertThat(grouped.keySet()).containsExactly(LoanType.BUSINESS, LoanType.GROUP);
        assertThat(grouped.get(LoanType.BUSINESS)).containsExactly("Branch manager");
        assertThat(grouped.get(LoanType.GROUP)).containsExactly("Branch manager", "Field officer");

        User twoWsDefaultGroup = new User();
        twoWsDefaultGroup.setId(10L);
        twoWsDefaultGroup.setDefaultWorkspace(LoanType.GROUP);
        when(userRepo.findById(10L)).thenReturn(Optional.of(twoWsDefaultGroup));
        assertThat(workspaces.effectiveDefault(10L)).isEqualTo(LoanType.GROUP);

        twoWsDefaultGroup.setDefaultWorkspace(null);
        assertThat(workspaces.effectiveDefault(10L)).isNull();

        when(repo.findActiveRoleRefs(11L)).thenReturn(List.of(ref("FO", "Field officer", RoleLoanType.GROUP)));
        User oneWsStoredGroup = new User();
        oneWsStoredGroup.setId(11L);
        oneWsStoredGroup.setDefaultWorkspace(LoanType.GROUP);
        when(userRepo.findById(11L)).thenReturn(Optional.of(oneWsStoredGroup));
        assertThat(workspaces.effectiveDefault(11L)).isNull();
    }

    private static ActiveRoleRef ref(String code, String name, RoleLoanType loanType) {
        return new ActiveRoleRef() {
            @Override
            public String getCode() {
                return code;
            }

            @Override
            public String getName() {
                return name;
            }

            @Override
            public RoleLoanType getLoanType() {
                return loanType;
            }
        };
    }
}

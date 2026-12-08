package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link Workspaces} (T-01 U5). */
class WorkspacesTest {

    private final UserRoleRepository repo = mock(UserRoleRepository.class);
    private final Workspaces workspaces = new Workspaces(repo);

    @Test
    void computesOrderedDistinctWorkspacesFromActiveRoleLoanTypes() {
        when(repo.findActiveRoleLoanTypes(1L)).thenReturn(List.of(RoleLoanType.BUSINESS));
        assertThat(workspaces.of(1L)).containsExactly(LoanType.BUSINESS);

        when(repo.findActiveRoleLoanTypes(2L)).thenReturn(List.of(RoleLoanType.BOTH));
        assertThat(workspaces.of(2L)).containsExactly(LoanType.BUSINESS, LoanType.GROUP);

        when(repo.findActiveRoleLoanTypes(3L)).thenReturn(List.of(RoleLoanType.GROUP, RoleLoanType.BUSINESS));
        assertThat(workspaces.of(3L)).containsExactly(LoanType.BUSINESS, LoanType.GROUP);

        when(repo.findActiveRoleLoanTypes(4L)).thenReturn(List.of());
        assertThat(workspaces.of(4L)).isEmpty();
    }
}

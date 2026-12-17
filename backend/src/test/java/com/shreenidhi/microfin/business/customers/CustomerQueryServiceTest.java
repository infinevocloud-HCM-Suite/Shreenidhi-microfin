package com.shreenidhi.microfin.business.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.business.customers.api.CustomerResponse;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import com.shreenidhi.microfin.business.customers.domain.Gender;
import com.shreenidhi.microfin.business.customers.domain.MaritalStatus;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.settings.LookupService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit test (U10) for {@link CustomerMapper} Aadhaar/PAN masking based on {@code customer.view_full_id}. */
class CustomerQueryServiceTest {

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test // U10
    void masksAadhaarAndPanUnlessUserHoldsViewFullId() {
        BranchReadService branchReadService = mock(BranchReadService.class);
        StateRepository stateRepository = mock(StateRepository.class);
        LookupService lookupService = mock(LookupService.class);
        when(branchReadService.nameOf(1L)).thenReturn(Optional.of("Main Branch"));
        State ka = new State();
        ka.setName("Karnataka");
        when(stateRepository.findById(1L)).thenReturn(Optional.of(ka));
        when(lookupService.values("BUSINESS_TYPE", true)).thenReturn(List.of());

        CustomerMapper mapper = new CustomerMapper(branchReadService, stateRepository, lookupService);
        Customer c = new Customer();
        c.setId(1L);
        c.setCustomerNumber("B01/26-27/00001");
        c.setName("Ramesh");
        c.setGender(Gender.MALE);
        c.setMaritalStatus(MaritalStatus.MARRIED);
        c.setDateOfBirth(LocalDate.of(1990, 1, 1));
        c.setPhone("9876543210");
        c.setStateId(1L);
        c.setBranchId(1L);
        c.setAadhaarNumber("234567890124");
        c.setPanNumber("ABCDE1234F");
        c.setStatus(CustomerStatus.ACTIVE);
        c.setVersion(0L);

        // Without VIEW_FULL_ID
        setUser(Map.of(CustomerPermissions.VIEW, DataScope.ALL));
        CustomerResponse masked = mapper.toResponse(c);
        assertThat(masked.aadhaarNumber()).isEqualTo("•••• •••• 0124");
        assertThat(masked.panNumber()).isEqualTo("••••••234F");

        // With VIEW_FULL_ID
        setUser(Map.of(
            CustomerPermissions.VIEW, DataScope.ALL,
            CustomerPermissions.VIEW_FULL_ID, DataScope.ALL
        ));
        CustomerResponse full = mapper.toResponse(c);
        assertThat(full.aadhaarNumber()).isEqualTo("234567890124");
        assertThat(full.panNumber()).isEqualTo("ABCDE1234F");
    }

    private static void setUser(Map<String, DataScope> perms) {
        CurrentUser user = new CurrentUser(10L, "u", "User", LoanType.BUSINESS, Set.of(1L), perms);
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }
}

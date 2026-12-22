package com.shreenidhi.microfin.business.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.business.customers.api.CustomerCreateRequest;
import com.shreenidhi.microfin.business.customers.api.CustomerIdentityRequest;
import com.shreenidhi.microfin.business.customers.api.CustomerResponse;
import com.shreenidhi.microfin.business.customers.api.CustomerStatusRequest;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import com.shreenidhi.microfin.business.customers.domain.Gender;
import com.shreenidhi.microfin.business.customers.domain.MaritalStatus;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.settings.LookupService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit tests (U6–U9) for {@link CustomerService}. */
class CustomerServiceTest {

    private CustomerRepository customerRepository;
    private BranchReadService branchReadService;
    private StateRepository stateRepository;
    private LookupService lookupService;
    private NumberGenerator numberGenerator;
    private AuditLogService auditLogService;
    private CustomerMapper mapper;
    private CustomerService service;

    @BeforeEach
    void setUp() {
        customerRepository = mock(CustomerRepository.class);
        branchReadService = mock(BranchReadService.class);
        stateRepository = mock(StateRepository.class);
        lookupService = mock(LookupService.class);
        numberGenerator = mock(NumberGenerator.class);
        auditLogService = mock(AuditLogService.class);
        mapper = mock(CustomerMapper.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-17T06:00:00Z"), AppTime.IST);
        service = new CustomerService(
            customerRepository, branchReadService, stateRepository,
            lookupService, numberGenerator, auditLogService, mapper, clock,
            mock(jakarta.persistence.EntityManager.class),
            mock(org.springframework.transaction.PlatformTransactionManager.class));

        CurrentUser user = new CurrentUser(
            10L, "staff", "Staff", LoanType.BUSINESS, Set.of(1L),
            Map.of(
                CustomerPermissions.CREATE, DataScope.ALL,
                CustomerPermissions.VIEW, DataScope.ALL,
                CustomerPermissions.EDIT_IDENTITY, DataScope.ALL,
                CustomerPermissions.STATUS, DataScope.ALL
            )
        );
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test // U6
    void createCollectsAllFieldValidationErrorsAtOnce() {
        when(branchReadService.activeBranchIds(any())).thenReturn(List.of());
        when(stateRepository.findById(99L)).thenReturn(Optional.empty());
        when(lookupService.exists("BUSINESS_TYPE", "BOGUS")).thenReturn(false);

        CustomerCreateRequest req = new CustomerCreateRequest(
            1L, "Test User", Gender.MALE, MaritalStatus.SINGLE,
            LocalDate.of(2015, 1, 1), "5000000000", "bad-email",
            "123 Street", "Bengaluru", 99L, "056001",
            "123456789012", "BADPAN", "Shop", "BOGUS"
        );

        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> {
                FieldValidationException fve = (FieldValidationException) ex;
                assertThat(fve.getErrors())
                    .extracting(FieldValidationError::field)
                    .containsExactlyInAnyOrder(
                        "branchId", "aadhaarNumber", "phone", "panNumber",
                        "pincode", "email", "dateOfBirth", "stateId", "businessType");
            });
        verify(numberGenerator, never()).next(any(), any(), any(), any());
    }

    @Test // U7
    void createRejectsDuplicateAadhaarWithCustomerNumberAndBranchName() {
        when(branchReadService.activeBranchIds(any())).thenReturn(List.of(1L));
        State activeState = new State();
        activeState.setActive(true);
        when(stateRepository.findById(1L)).thenReturn(Optional.of(activeState));
        when(lookupService.exists("BUSINESS_TYPE", "RETAIL")).thenReturn(true);

        Customer existing = new Customer();
        existing.setId(42L);
        existing.setCustomerNumber("B01/26-27/00007");
        existing.setBranchId(1L);
        when(customerRepository.findByAadhaarNumber("234567890124")).thenReturn(Optional.of(existing));
        when(branchReadService.nameOf(1L)).thenReturn(Optional.of("Main Branch"));

        CustomerCreateRequest req = new CustomerCreateRequest(
            1L, "Test User", Gender.MALE, MaritalStatus.MARRIED,
            LocalDate.of(1990, 1, 1), "9876543210", null,
            "123 Street", "Bengaluru", 1L, "560001",
            "2345 6789 0124", "abcde1234f", "My Shop", "RETAIL"
        );

        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ConflictException.class)
            .satisfies(ex -> {
                ConflictException ce = (ConflictException) ex;
                assertThat(ce.getCode()).isEqualTo("AADHAAR_EXISTS");
                assertThat(ce.getProperties())
                    .containsEntry("customerNumber", "B01/26-27/00007")
                    .containsEntry("branchName", "Main Branch");
            });
        verify(numberGenerator, never()).next(any(), any(), any(), any());
    }

    @Test // U8
    @SuppressWarnings("unchecked")
    void updateIdentityValidatesNothingToChangeAndClearsNeedsReview() {
        Customer existing = new Customer();
        existing.setId(5L);
        existing.setVersion(0L);
        existing.setName("Old Name");
        existing.setAadhaarNumber("234567890124");
        existing.setPhone("9876543210");
        existing.setDateOfBirth(LocalDate.of(1990, 5, 10));
        existing.setPanNumber("ABCDE1234F");
        existing.setNeedsReview(true);
        existing.setStatus(CustomerStatus.ACTIVE);
        existing.setBranchId(1L);

        when(customerRepository.findOne(any(Specification.class))).thenReturn(Optional.of(existing));

        CustomerIdentityRequest emptyReq = new CustomerIdentityRequest(
            0L, null, null, null, null, null, "Fixing missing details");
        assertThatThrownBy(() -> service.updateIdentity(5L, emptyReq))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("NOTHING_TO_CHANGE");

        when(customerRepository.saveAndFlush(any(Customer.class))).thenAnswer(inv -> inv.getArgument(0));
        when(mapper.toResponse(any(Customer.class))).thenReturn(mock(CustomerResponse.class));

        CustomerIdentityRequest validReq = new CustomerIdentityRequest(
            0L, "New Name", null, null, null, null, "Correcting spelling");
        service.updateIdentity(5L, validReq);

        assertThat(existing.isNeedsReview()).isFalse();
        assertThat(existing.getName()).isEqualTo("New Name");
        verify(auditLogService).record(any());
    }

    @Test // U9
    @SuppressWarnings("unchecked")
    void changeStatusRejectsSameStatusAndMissingReason() {
        Customer existing = new Customer();
        existing.setId(7L);
        existing.setVersion(1L);
        existing.setStatus(CustomerStatus.ACTIVE);
        existing.setBranchId(1L);

        when(customerRepository.findOne(any(Specification.class))).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.changeStatus(
            7L, new CustomerStatusRequest(1L, CustomerStatus.ACTIVE, "Valid reason")))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("STATUS_UNCHANGED");

        assertThatThrownBy(() -> service.changeStatus(
            7L, new CustomerStatusRequest(1L, CustomerStatus.BLACKLISTED, "bad")))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("REASON_REQUIRED");
    }
}

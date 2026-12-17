package com.shreenidhi.microfin.business.customers;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerFileRepository;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.files.FileUploadService;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.files.FileLinks;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.settings.LookupService;
import java.time.Clock;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

/** Unit tests (U11) for {@link CustomerFileService}. */
class CustomerFileServiceTest {

    private CustomerFileRepository fileRepository;
    private CustomerService customerService;
    private FileUploadService fileUploadService;
    private LookupService lookupService;
    private CustomerFileService service;

    @BeforeEach
    void setUp() {
        fileRepository = mock(CustomerFileRepository.class);
        customerService = mock(CustomerService.class);
        fileUploadService = mock(FileUploadService.class);
        lookupService = mock(LookupService.class);
        when(lookupService.exists("FILE_TYPE", "PHOTO")).thenReturn(true);
        service = new CustomerFileService(
            fileRepository,
            customerService,
            fileUploadService,
            mock(FileLinks.class),
            mock(StaffReadService.class),
            lookupService,
            mock(AuditLogService.class),
            mock(CustomerMapper.class),
            Clock.fixed(Instant.parse("2026-12-17T06:00:00Z"), AppTime.IST)
        );
        Customer customer = new Customer();
        customer.setId(1L);
        when(customerService.loadInViewScope(1L)).thenReturn(customer);
        doNothing().when(customerService).assertActionScope(CustomerPermissions.EDIT, customer);
    }

    @Test // U11
    void rejectsDisallowedFileTypeAndEnforces30FileLimit() {
        MockMultipartFile file = new MockMultipartFile(
            "file", "shop.jpg", "image/jpeg", new byte[] {1, 2, 3});

        assertThatThrownBy(() -> service.upload(1L, "SHOP_FRONT", file))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("FILE_TYPE_NOT_ALLOWED_HERE");

        when(fileRepository.countByCustomerIdAndActiveTrue(1L)).thenReturn(30L);
        assertThatThrownBy(() -> service.upload(1L, "PHOTO", file))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("CUSTOMER_FILE_LIMIT");

        verify(fileUploadService, never()).store(any(), any());
    }
}

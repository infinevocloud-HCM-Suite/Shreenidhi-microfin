package com.shreenidhi.microfin.business.customers;

import com.shreenidhi.microfin.business.customers.api.CustomerListRow;
import com.shreenidhi.microfin.business.customers.api.CustomerResponse;
import com.shreenidhi.microfin.business.customers.api.CustomerSummary;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.text.Mask;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.core.settings.api.LookupValueDto;
import java.util.Collections;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Maps {@link Customer} entities to API DTOs with permission-aware Aadhaar/PAN masking. */
@Component
@RequiredArgsConstructor
class CustomerMapper {

    private final BranchReadService branchReadService;
    private final StateRepository stateRepository;
    private final LookupService lookupService;

    boolean canViewFullId() {
        return CurrentUsers.find()
            .map(u -> u.hasAction(CustomerPermissions.VIEW_FULL_ID))
            .orElse(false);
    }

    String maskOrFullAadhaar(String aadhaar, boolean fullId) {
        if (aadhaar == null) {
            return null;
        }
        return fullId ? aadhaar : Mask.aadhaar(aadhaar);
    }

    String maskOrFullPan(String pan, boolean fullId) {
        if (pan == null) {
            return null;
        }
        return fullId ? pan : Mask.pan(pan);
    }

    CustomerResponse toResponse(Customer c) {
        boolean fullId = canViewFullId();
        String stateName = c.getStateId() == null
            ? null
            : stateRepository.findById(c.getStateId()).map(State::getName).orElse(null);
        String branchName = branchReadService.nameOf(c.getBranchId()).orElse(null);
        String businessTypeLabel = resolveBusinessTypeLabel(c.getBusinessType());
        return new CustomerResponse(
            c.getId(),
            c.getCustomerNumber(),
            c.getName(),
            c.getGender(),
            c.getMaritalStatus(),
            c.getDateOfBirth(),
            c.getPhone(),
            c.getEmail(),
            c.getAddress(),
            c.getDistrict(),
            c.getStateId(),
            stateName,
            c.getPincode(),
            maskOrFullAadhaar(c.getAadhaarNumber(), fullId),
            maskOrFullPan(c.getPanNumber(), fullId),
            c.getBusinessName(),
            c.getBusinessType(),
            businessTypeLabel,
            c.getBranchId(),
            branchName,
            c.getStatus(),
            c.getStatusReason(),
            c.isNeedsReview(),
            c.getVersion(),
            c.getCreatedAt()
        );
    }

    CustomerListRow toListRow(Customer c, Map<Long, String> branchNames, long activeLoans, boolean fullId) {
        return new CustomerListRow(
            c.getId(),
            c.getCustomerNumber(),
            c.getName(),
            c.getPhone(),
            maskOrFullAadhaar(c.getAadhaarNumber(), fullId),
            branchNames.getOrDefault(c.getBranchId(), ""),
            c.getStatus(),
            c.isNeedsReview(),
            activeLoans
        );
    }

    CustomerSummary toSummary(Customer c, long activeLoans, long totalLoans) {
        boolean fullId = canViewFullId();
        String branchName = branchReadService.nameOf(c.getBranchId()).orElse("");
        return new CustomerSummary(
            c.getId(),
            c.getCustomerNumber(),
            c.getName(),
            c.getPhone(),
            maskOrFullAadhaar(c.getAadhaarNumber(), fullId),
            c.getBranchId(),
            branchName,
            c.getStatus(),
            activeLoans,
            totalLoans
        );
    }

    Map<String, String> lookupLabels(String typeCode) {
        try {
            return lookupService.values(typeCode, true).stream()
                .collect(Collectors.toMap(LookupValueDto::code, LookupValueDto::label, (a, b) -> a));
        } catch (RuntimeException ex) {
            return Collections.emptyMap();
        }
    }

    private String resolveBusinessTypeLabel(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return lookupLabels("BUSINESS_TYPE").get(code);
    }
}

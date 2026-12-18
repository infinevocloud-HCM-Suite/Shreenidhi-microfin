package com.shreenidhi.microfin.business.customers;

import com.shreenidhi.microfin.business.customers.api.CustomerCreateRequest;
import com.shreenidhi.microfin.business.customers.api.CustomerIdentityRequest;
import com.shreenidhi.microfin.business.customers.api.CustomerResponse;
import com.shreenidhi.microfin.business.customers.api.CustomerStatusRequest;
import com.shreenidhi.microfin.business.customers.api.CustomerUpdateRequest;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.identity.IdentityRules;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.settings.LookupService;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Single write service for {@code sn_business.customer}. */
@Service
@RequiredArgsConstructor
public class CustomerService {

    private static final int MIN_AGE = 18;
    private static final int REASON_MIN = 5;
    private static final int REASON_MAX = 200;

    private final CustomerRepository customerRepository;
    private final BranchReadService branchReadService;
    private final StateRepository stateRepository;
    private final LookupService lookupService;
    private final NumberGenerator numberGenerator;
    private final AuditLogService auditLogService;
    private final CustomerMapper mapper;
    private final Clock clock;
    private final EntityManager entityManager;
    private final PlatformTransactionManager transactionManager;

    @Transactional
    public CustomerResponse create(CustomerCreateRequest req) {
        CurrentUsers.require();
        DataScopes.filter(CustomerPermissions.CREATE).assertBranch(req.branchId());

        List<FieldValidationError> errors = new ArrayList<>();
        if (!branchReadService.activeBranchIds(List.of(RoleLoanType.BUSINESS, RoleLoanType.BOTH))
                .contains(req.branchId())) {
            errors.add(new FieldValidationError("branchId", "INACTIVE_BRANCH",
                "Branch is inactive or does not support business loans"));
        }

        String aadhaar = IdentityRules.normalizeAadhaar(req.aadhaarNumber());
        String phone = IdentityRules.normalizePhone(req.phone());
        String pan = IdentityRules.normalizePan(req.panNumber());
        String pincode = IdentityRules.normalizePincode(req.pincode());
        String email = IdentityRules.normalizeEmail(req.email());
        String businessType = trimToNull(req.businessType());
        LocalDate today = AppTime.today(clock);

        if (!IdentityRules.isValidAadhaar(aadhaar)) {
            errors.add(new FieldValidationError("aadhaarNumber", "INVALID_AADHAAR",
                "Check the Aadhaar number; it is not valid"));
        }
        if (!IdentityRules.isValidPhone(phone)) {
            errors.add(new FieldValidationError("phone", "INVALID_PHONE",
                "Phone must be 10 digits starting with 6-9"));
        }
        if (!IdentityRules.isValidPan(pan)) {
            errors.add(new FieldValidationError("panNumber", "INVALID_PAN",
                "PAN must match AAAAA9999A"));
        }
        if (!IdentityRules.isValidPincode(pincode)) {
            errors.add(new FieldValidationError("pincode", "INVALID_PINCODE",
                "Pincode must be 6 digits starting with 1-9"));
        }
        if (email != null && !IdentityRules.isValidEmail(email)) {
            errors.add(new FieldValidationError("email", "INVALID_EMAIL",
                "Email address is not valid"));
        }
        if (IdentityRules.ageOn(req.dateOfBirth(), today) < MIN_AGE) {
            errors.add(new FieldValidationError("dateOfBirth", "UNDER_AGE",
                "Customer must be at least 18 years old"));
        }
        validateStateAndBusinessType(req.stateId(), businessType, errors);

        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        checkUniqueness(null, aadhaar, phone, pan);

        Customer customer = new Customer();
        customer.setCustomerNumber(numberGenerator.next(NumberKind.CUSTOMER, LoanType.BUSINESS, req.branchId(), today));
        customer.setBranchId(req.branchId());
        customer.setName(req.name().trim());
        customer.setGender(req.gender());
        customer.setMaritalStatus(req.maritalStatus());
        customer.setDateOfBirth(req.dateOfBirth());
        customer.setAadhaarNumber(aadhaar);
        customer.setPhone(phone);
        customer.setPanNumber(pan);
        customer.setEmail(email);
        customer.setAddress(req.address().trim());
        customer.setDistrict(req.district().trim());
        customer.setStateId(req.stateId());
        customer.setPincode(pincode);
        customer.setBusinessName(trimToNull(req.businessName()));
        customer.setBusinessType(businessType);
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setNeedsReview(false);

        Customer saved = saveAndFlushMappingConflicts(customer, aadhaar, phone, pan);
        auditLogService.record(new AuditEvent(
            "sn_business", "customer", saved.getId(), AuditAction.INSERT, null, snapshot(saved), null));
        return mapper.toResponse(saved);
    }

    @Transactional
    public CustomerResponse update(Long id, CustomerUpdateRequest req) {
        Customer customer = loadInViewScope(id);
        assertActionScope(CustomerPermissions.EDIT, customer);
        checkVersion(customer, req.version());

        String pincode = IdentityRules.normalizePincode(req.pincode());
        String email = IdentityRules.normalizeEmail(req.email());
        String businessType = trimToNull(req.businessType());

        List<FieldValidationError> errors = new ArrayList<>();
        if (!IdentityRules.isValidPincode(pincode)) {
            errors.add(new FieldValidationError("pincode", "INVALID_PINCODE",
                "Pincode must be 6 digits starting with 1-9"));
        }
        if (email != null && !IdentityRules.isValidEmail(email)) {
            errors.add(new FieldValidationError("email", "INVALID_EMAIL",
                "Email address is not valid"));
        }
        validateStateAndBusinessType(req.stateId(), businessType, errors);
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        recordChange(before, after, "gender", customer.getGender(), req.gender());
        recordChange(before, after, "maritalStatus", customer.getMaritalStatus(), req.maritalStatus());
        recordChange(before, after, "email", customer.getEmail(), email);
        recordChange(before, after, "address", customer.getAddress(), req.address().trim());
        recordChange(before, after, "district", customer.getDistrict(), req.district().trim());
        recordChange(before, after, "stateId", customer.getStateId(), req.stateId());
        recordChange(before, after, "pincode", customer.getPincode(), pincode);
        recordChange(before, after, "businessName", customer.getBusinessName(), trimToNull(req.businessName()));
        recordChange(before, after, "businessType", customer.getBusinessType(), businessType);

        customer.setGender(req.gender());
        customer.setMaritalStatus(req.maritalStatus());
        customer.setEmail(email);
        customer.setAddress(req.address().trim());
        customer.setDistrict(req.district().trim());
        customer.setStateId(req.stateId());
        customer.setPincode(pincode);
        customer.setBusinessName(trimToNull(req.businessName()));
        customer.setBusinessType(businessType);

        Customer saved = customerRepository.saveAndFlush(customer);
        if (!after.isEmpty()) {
            auditLogService.record(new AuditEvent(
                "sn_business", "customer", saved.getId(), AuditAction.UPDATE, before, after, null));
        }
        return mapper.toResponse(saved);
    }

    @Transactional
    public CustomerResponse updateIdentity(Long id, CustomerIdentityRequest req) {
        Customer customer = loadInViewScope(id);
        assertActionScope(CustomerPermissions.EDIT_IDENTITY, customer);

        String reason = requireReason(req.reason());
        String newName = trimToNull(req.name());
        LocalDate newDob = req.dateOfBirth();
        String newAadhaar = req.aadhaarNumber() == null ? null : IdentityRules.normalizeAadhaar(req.aadhaarNumber());
        String newPhone = req.phone() == null ? null : IdentityRules.normalizePhone(req.phone());
        String newPan = req.panNumber() == null ? null : IdentityRules.normalizePan(req.panNumber());

        if (newName == null && newDob == null && newAadhaar == null && newPhone == null && newPan == null) {
            throw new RuleViolationException("NOTHING_TO_CHANGE", "Provide at least one identity field to update");
        }
        checkVersion(customer, req.version());

        List<FieldValidationError> errors = new ArrayList<>();
        LocalDate today = AppTime.today(clock);
        if (newAadhaar != null && !IdentityRules.isValidAadhaar(newAadhaar)) {
            errors.add(new FieldValidationError("aadhaarNumber", "INVALID_AADHAAR",
                "Check the Aadhaar number; it is not valid"));
        }
        if (newPhone != null && !IdentityRules.isValidPhone(newPhone)) {
            errors.add(new FieldValidationError("phone", "INVALID_PHONE",
                "Phone must be 10 digits starting with 6-9"));
        }
        if (newPan != null && !IdentityRules.isValidPan(newPan)) {
            errors.add(new FieldValidationError("panNumber", "INVALID_PAN",
                "PAN must match AAAAA9999A"));
        }
        if (newDob != null && IdentityRules.ageOn(newDob, today) < MIN_AGE) {
            errors.add(new FieldValidationError("dateOfBirth", "UNDER_AGE",
                "Customer must be at least 18 years old"));
        }
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        checkUniqueness(id, newAadhaar, newPhone, newPan);

        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        if (newName != null) {
            recordChange(before, after, "name", customer.getName(), newName);
            customer.setName(newName);
        }
        if (newDob != null) {
            recordChange(before, after, "dateOfBirth", customer.getDateOfBirth(), newDob);
            customer.setDateOfBirth(newDob);
        }
        if (newAadhaar != null) {
            recordChange(before, after, "aadhaarNumber", customer.getAadhaarNumber(), newAadhaar);
            customer.setAadhaarNumber(newAadhaar);
        }
        if (newPhone != null) {
            recordChange(before, after, "phone", customer.getPhone(), newPhone);
            customer.setPhone(newPhone);
        }
        if (newPan != null) {
            recordChange(before, after, "panNumber", customer.getPanNumber(), newPan);
            customer.setPanNumber(newPan);
        }

        if (customer.isNeedsReview()
                && IdentityRules.isValidAadhaar(customer.getAadhaarNumber())
                && IdentityRules.isValidPhone(customer.getPhone())
                && customer.getDateOfBirth() != null) {
            recordChange(before, after, "needsReview", true, false);
            customer.setNeedsReview(false);
        }

        Customer saved = saveAndFlushMappingConflicts(
            customer,
            customer.getAadhaarNumber(),
            customer.getPhone(),
            customer.getPanNumber());
        if (!after.isEmpty()) {
            auditLogService.record(new AuditEvent(
                "sn_business", "customer", saved.getId(), AuditAction.UPDATE, before, after, reason));
        }
        return mapper.toResponse(saved);
    }

    @Transactional
    public CustomerResponse changeStatus(Long id, CustomerStatusRequest req) {
        Customer customer = loadInViewScope(id);
        assertActionScope(CustomerPermissions.STATUS, customer);

        String reason = requireReason(req.reason());
        checkVersion(customer, req.version());

        if (customer.getStatus() == req.status()) {
            throw new RuleViolationException("STATUS_UNCHANGED", "Customer already has status " + req.status());
        }

        Map<String, Object> before = Map.of("status", customer.getStatus().name());
        Map<String, Object> after = Map.of("status", req.status().name());

        customer.setStatus(req.status());
        customer.setStatusReason(reason);
        customer.setStatusChangedAt(AppTime.now(clock));
        customer.setStatusChangedBy(CurrentUsers.require().userId());

        Customer saved = customerRepository.saveAndFlush(customer);
        auditLogService.record(new AuditEvent(
            "sn_business", "customer", saved.getId(), AuditAction.STATUS, before, after, reason));
        return mapper.toResponse(saved);
    }

    Customer loadInViewScope(Long id) {
        if (!CurrentUsers.require().hasAction(CustomerPermissions.VIEW)) {
            throw new NotFoundException("Customer", id);
        }
        Specification<Customer> spec = CustomerScope.viewSpec(AppTime.today(clock))
            .and((root, query, cb) -> cb.equal(root.get("id"), id));
        return customerRepository.findOne(spec)
            .orElseThrow(() -> new NotFoundException("Customer", id));
    }

    void assertActionScope(String permissionCode, Customer customer) {
        Specification<Customer> spec = CustomerScope.actionSpec(permissionCode, AppTime.today(clock))
            .and((root, query, cb) -> cb.equal(root.get("id"), customer.getId()));
        if (customerRepository.findOne(spec).isEmpty()) {
            throw new AccessDeniedException("Customer is outside scope for " + permissionCode);
        }
    }

    static String requireReason(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.length() < REASON_MIN || trimmed.length() > REASON_MAX) {
            throw new RuleViolationException("REASON_REQUIRED",
                "Reason must be between " + REASON_MIN + " and " + REASON_MAX + " characters");
        }
        return trimmed;
    }

    private void validateStateAndBusinessType(Long stateId, String businessType, List<FieldValidationError> errors) {
        if (stateRepository.findById(stateId).filter(State::isActive).isEmpty()) {
            errors.add(new FieldValidationError("stateId", "UNKNOWN_STATE", "State is missing or inactive"));
        }
        if (businessType != null && !lookupService.exists("BUSINESS_TYPE", businessType)) {
            errors.add(new FieldValidationError("businessType", "UNKNOWN_BUSINESS_TYPE",
                "Business type is not active"));
        }
    }

    private void checkUniqueness(Long excludeId, String aadhaar, String phone, String pan) {
        if (aadhaar != null) {
            customerRepository.findByAadhaarNumber(aadhaar)
                .filter(existing -> !existing.getId().equals(excludeId))
                .ifPresent(existing -> {
                    throw duplicateConflict("AADHAAR_EXISTS", "Aadhaar already registered", existing);
                });
        }
        if (phone != null) {
            customerRepository.findByPhoneKey(phone)
                .filter(existing -> !existing.getId().equals(excludeId))
                .ifPresent(existing -> {
                    throw duplicateConflict("PHONE_IN_USE", "Phone already in use", existing);
                });
        }
        if (pan != null) {
            customerRepository.findByPanNumber(pan)
                .filter(existing -> !existing.getId().equals(excludeId))
                .ifPresent(existing -> {
                    throw duplicateConflict("PAN_EXISTS", "PAN already registered", existing);
                });
        }
    }

    private Customer saveAndFlushMappingConflicts(Customer customer, String aadhaar, String phone, String pan) {
        try {
            return customerRepository.saveAndFlush(customer);
        } catch (DataIntegrityViolationException ex) {
            entityManager.clear();
            String message = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
            if (message.contains("uk_customer_aadhaar")) {
                Optional<Customer> existing = aadhaar == null ? Optional.empty() : readInNewTx(
                    () -> customerRepository.findByAadhaarNumber(aadhaar));
                throw existing
                    .map(c -> duplicateConflict("AADHAAR_EXISTS", "Aadhaar already registered", c))
                    .orElseGet(() -> new ConflictException("AADHAAR_EXISTS", "Aadhaar already registered"));
            }
            if (message.contains("uk_customer_phone_key")) {
                Optional<Customer> existing = phone == null ? Optional.empty() : readInNewTx(
                    () -> customerRepository.findByPhoneKey(phone));
                throw existing
                    .map(c -> duplicateConflict("PHONE_IN_USE", "Phone already in use", c))
                    .orElseGet(() -> new ConflictException("PHONE_IN_USE", "Phone already in use"));
            }
            if (message.contains("uk_customer_pan")) {
                Optional<Customer> existing = pan == null ? Optional.empty() : readInNewTx(
                    () -> customerRepository.findByPanNumber(pan));
                throw existing
                    .map(c -> duplicateConflict("PAN_EXISTS", "PAN already registered", c))
                    .orElseGet(() -> new ConflictException("PAN_EXISTS", "PAN already registered"));
            }
            throw ex;
        }
    }

    private <T> T readInNewTx(java.util.function.Supplier<T> reader) {
        TransactionTemplate tt = new TransactionTemplate(transactionManager);
        tt.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tt.setReadOnly(true);
        return tt.execute(status -> reader.get());
    }

    private ConflictException duplicateConflict(String code, String detail, Customer existing) {
        String branchName = branchReadService.nameOf(existing.getBranchId()).orElse("");
        return new ConflictException(code, detail, Map.of(
            "customerNumber", existing.getCustomerNumber(),
            "branchName", branchName
        ));
    }

    private static void checkVersion(Customer customer, Long expectedVersion) {
        if (!Objects.equals(customer.getVersion(), expectedVersion)) {
            throw new ConflictException("Customer was modified by another user");
        }
    }

    private static Map<String, Object> snapshot(Customer c) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("customerNumber", c.getCustomerNumber());
        map.put("name", c.getName());
        map.put("aadhaarNumber", c.getAadhaarNumber());
        map.put("panNumber", c.getPanNumber());
        map.put("phone", c.getPhone());
        map.put("branchId", c.getBranchId());
        map.put("status", c.getStatus().name());
        return map;
    }

    private static void recordChange(
        Map<String, Object> before, Map<String, Object> after, String key, Object oldVal, Object newVal
    ) {
        if (!Objects.equals(oldVal, newVal)) {
            before.put(key, oldVal);
            after.put(key, newVal);
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

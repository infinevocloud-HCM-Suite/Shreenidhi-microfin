package com.shreenidhi.microfin.group.members;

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
import com.shreenidhi.microfin.common.security.ScopeSpecifications;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.group.members.api.MemberCreateRequest;
import com.shreenidhi.microfin.group.members.api.MemberIdentityRequest;
import com.shreenidhi.microfin.group.members.api.MemberResponse;
import com.shreenidhi.microfin.group.members.api.MemberStatusRequest;
import com.shreenidhi.microfin.group.members.api.MemberUpdateRequest;
import com.shreenidhi.microfin.group.members.api.NomineeCreateRequest;
import com.shreenidhi.microfin.group.members.api.NomineeUpdateRequest;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.group.members.domain.MemberStatus;
import com.shreenidhi.microfin.group.members.domain.Nominee;
import com.shreenidhi.microfin.group.members.domain.NomineeRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Single write service for {@code sn_group.member} and {@code sn_group.nominee}. */
@Service
@RequiredArgsConstructor
public class MemberService {

    private static final int MIN_AGE = 18;
    private static final int REASON_MIN = 5;
    private static final int REASON_MAX = 200;

    private final MemberRepository memberRepository;
    private final NomineeRepository nomineeRepository;
    private final BranchReadService branchReadService;
    private final LookupService lookupService;
    private final NumberGenerator numberGenerator;
    private final AuditLogService auditLogService;
    private final MemberMapper mapper;
    private final Clock clock;
    private final EntityManager entityManager;
    private final PlatformTransactionManager transactionManager;

    @Transactional
    public MemberResponse create(MemberCreateRequest req) {
        CurrentUsers.require();
        DataScopes.filter(MemberPermissions.CREATE).assertBranch(req.branchId());

        List<FieldValidationError> errors = new ArrayList<>();
        if (!branchReadService.activeBranchIds(List.of(RoleLoanType.GROUP, RoleLoanType.BOTH))
                .contains(req.branchId())) {
            errors.add(new FieldValidationError("branchId", "INACTIVE_BRANCH",
                "Branch is inactive or does not support group loans"));
        }

        String aadhaar = IdentityRules.normalizeAadhaar(req.aadhaarNumber());
        String phone = IdentityRules.normalizePhone(req.phone());
        String pan = IdentityRules.normalizePan(req.panNumber());
        String presentPincode = IdentityRules.normalizePincode(req.presentPincode());
        String permanentPincode = req.permanentPincode() == null
            ? null
            : IdentityRules.normalizePincode(req.permanentPincode());
        String occupation = trimToNull(req.occupation());
        BigDecimal monthlyIncome = normalizeIncome(req.monthlyIncome());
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
        if (!IdentityRules.isValidPincode(presentPincode)) {
            errors.add(new FieldValidationError("presentPincode", "INVALID_PINCODE",
                "Present pincode must be 6 digits starting with 1-9"));
        }
        if (permanentPincode != null && !permanentPincode.isEmpty()
                && !IdentityRules.isValidPincode(permanentPincode)) {
            errors.add(new FieldValidationError("permanentPincode", "INVALID_PINCODE",
                "Permanent pincode must be 6 digits starting with 1-9"));
        }
        if (monthlyIncome != null && monthlyIncome.signum() < 0) {
            errors.add(new FieldValidationError("monthlyIncome", "INVALID_INCOME",
                "Monthly income cannot be negative"));
        }
        if (IdentityRules.ageOn(req.dateOfBirth(), today) < MIN_AGE) {
            errors.add(new FieldValidationError("dateOfBirth", "UNDER_AGE",
                "Member must be at least 18 years old"));
        }
        if (occupation != null && !lookupService.exists("OCCUPATION", occupation)) {
            errors.add(new FieldValidationError("occupation", "UNKNOWN_OCCUPATION",
                "Occupation is not active"));
        }

        NomineeCreateRequest nomReq = req.nominee();
        String nomineeAadhaar = IdentityRules.normalizeAadhaar(nomReq.aadhaarNumber());
        String nomineePhone = IdentityRules.normalizePhone(nomReq.phone());
        String nomineePan = trimToNull(nomReq.panNumber()) == null ? null : IdentityRules.normalizePan(nomReq.panNumber());
        String nomineePincode = trimToNull(nomReq.pincode()) == null ? null : IdentityRules.normalizePincode(nomReq.pincode());
        validateNomineeCreate(nomReq, nomineeAadhaar, nomineePhone, nomineePan, nomineePincode, aadhaar, today, errors);

        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        checkAadhaarUniqueness(null, aadhaar);

        Member member = new Member();
        member.setMemberNumber(numberGenerator.next(NumberKind.MEMBER, LoanType.GROUP, req.branchId(), today));
        member.setBranchId(req.branchId());
        member.setFirstName(req.firstName().trim());
        member.setMiddleName(trimToNull(req.middleName()));
        member.setLastName(req.lastName().trim());
        member.setFatherName(trimToNull(req.fatherName()));
        member.setMotherName(trimToNull(req.motherName()));
        member.setSpouseName(trimToNull(req.spouseName()));
        member.setDateOfBirth(req.dateOfBirth());
        member.setGender(req.gender());
        member.setMaritalStatus(req.maritalStatus());
        member.setReligion(trimToNull(req.religion()));
        member.setCategory(trimToNull(req.category()));
        member.setSubCaste(trimToNull(req.subCaste()));
        member.setAadhaarNumber(aadhaar);
        member.setPhone(phone);
        member.setPanNumber(pan);
        member.setHouseType(trimToNull(req.houseType()));
        member.setPresentAddressLine1(req.presentAddressLine1().trim());
        member.setPresentAddressLine2(trimToNull(req.presentAddressLine2()));
        member.setPresentPincode(presentPincode);
        member.setPermanentAddressLine1(trimToNull(req.permanentAddressLine1()));
        member.setPermanentAddressLine2(trimToNull(req.permanentAddressLine2()));
        member.setPermanentPincode(trimToNull(permanentPincode));
        member.setYearsAtAddress(req.yearsAtAddress());
        member.setMonthlyIncome(monthlyIncome);
        member.setOccupation(occupation);
        member.setOccupationDetails(trimToNull(req.occupationDetails()));
        member.setStatus(MemberStatus.ACTIVE);
        member.setNeedsReview(false);

        Member saved = saveAndFlushMappingConflicts(member, aadhaar);

        Nominee nominee = new Nominee();
        nominee.setMemberId(saved.getId());
        nominee.setName(nomReq.name().trim());
        nominee.setRelation(nomReq.relation().trim());
        nominee.setRelationOther(trimToNull(nomReq.relationOther()));
        nominee.setFatherName(trimToNull(nomReq.fatherName()));
        nominee.setMotherName(trimToNull(nomReq.motherName()));
        nominee.setSpouseName(trimToNull(nomReq.spouseName()));
        nominee.setDateOfBirth(nomReq.dateOfBirth());
        nominee.setGender(nomReq.gender());
        nominee.setMaritalStatus(nomReq.maritalStatus());
        nominee.setOccupationDetails(trimToNull(nomReq.occupationDetails()));
        nominee.setPhone(nomineePhone);
        nominee.setAadhaarNumber(nomineeAadhaar);
        nominee.setPanNumber(nomineePan);
        nominee.setAddressLine1(trimToNull(nomReq.addressLine1()));
        nominee.setAddressLine2(trimToNull(nomReq.addressLine2()));
        nominee.setPincode(nomineePincode);
        Nominee savedNominee = nomineeRepository.saveAndFlush(nominee);

        auditLogService.record(new AuditEvent(
            "sn_group", "member", saved.getId(), AuditAction.INSERT, null, snapshot(saved, savedNominee), null));
        return mapper.toResponse(saved, savedNominee);
    }

    @Transactional
    public MemberResponse update(Long id, MemberUpdateRequest req) {
        Member member = loadInViewScope(id);
        assertActionScope(MemberPermissions.EDIT, member);
        checkVersion(member, req.version());

        String presentPincode = trimToNull(req.presentPincode()) == null
            ? null
            : IdentityRules.normalizePincode(req.presentPincode());
        String permanentPincode = trimToNull(req.permanentPincode()) == null
            ? null
            : IdentityRules.normalizePincode(req.permanentPincode());
        String occupation = trimToNull(req.occupation());
        BigDecimal monthlyIncome = normalizeIncome(req.monthlyIncome());
        LocalDate today = AppTime.today(clock);

        List<FieldValidationError> errors = new ArrayList<>();
        if (presentPincode != null && !IdentityRules.isValidPincode(presentPincode)) {
            errors.add(new FieldValidationError("presentPincode", "INVALID_PINCODE",
                "Present pincode must be 6 digits starting with 1-9"));
        }
        if (permanentPincode != null && !IdentityRules.isValidPincode(permanentPincode)) {
            errors.add(new FieldValidationError("permanentPincode", "INVALID_PINCODE",
                "Permanent pincode must be 6 digits starting with 1-9"));
        }
        if (monthlyIncome != null && monthlyIncome.signum() < 0) {
            errors.add(new FieldValidationError("monthlyIncome", "INVALID_INCOME",
                "Monthly income cannot be negative"));
        }
        if (occupation != null && !lookupService.exists("OCCUPATION", occupation)) {
            errors.add(new FieldValidationError("occupation", "UNKNOWN_OCCUPATION",
                "Occupation is not active"));
        }

        NomineeUpdateRequest nomReq = req.nominee();
        String nomineePhone = null;
        String nomineePincode = null;
        if (nomReq != null) {
            nomineePhone = trimToNull(nomReq.phone()) == null ? null : IdentityRules.normalizePhone(nomReq.phone());
            nomineePincode = trimToNull(nomReq.pincode()) == null ? null : IdentityRules.normalizePincode(nomReq.pincode());
            if (!lookupService.exists("RELATION", nomReq.relation().trim())) {
                errors.add(new FieldValidationError("nominee.relation", "UNKNOWN_RELATION",
                    "Nominee relation is not active"));
            }
            if (nomReq.dateOfBirth() != null && nomReq.dateOfBirth().isAfter(today)) {
                errors.add(new FieldValidationError("nominee.dateOfBirth", "FUTURE_DATE",
                    "Nominee date of birth cannot be in the future"));
            }
            if (nomineePhone != null && !IdentityRules.isValidPhone(nomineePhone)) {
                errors.add(new FieldValidationError("nominee.phone", "INVALID_PHONE",
                    "Nominee phone must be 10 digits starting with 6-9"));
            }
            if (nomineePincode != null && !IdentityRules.isValidPincode(nomineePincode)) {
                errors.add(new FieldValidationError("nominee.pincode", "INVALID_PINCODE",
                    "Nominee pincode must be 6 digits starting with 1-9"));
            }
        }

        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        recordChange(before, after, "middleName", member.getMiddleName(), trimToNull(req.middleName()));
        recordChange(before, after, "fatherName", member.getFatherName(), trimToNull(req.fatherName()));
        recordChange(before, after, "motherName", member.getMotherName(), trimToNull(req.motherName()));
        recordChange(before, after, "spouseName", member.getSpouseName(), trimToNull(req.spouseName()));
        recordChange(before, after, "gender", member.getGender(), req.gender());
        recordChange(before, after, "maritalStatus", member.getMaritalStatus(), req.maritalStatus());
        recordChange(before, after, "religion", member.getReligion(), trimToNull(req.religion()));
        recordChange(before, after, "category", member.getCategory(), trimToNull(req.category()));
        recordChange(before, after, "subCaste", member.getSubCaste(), trimToNull(req.subCaste()));
        recordChange(before, after, "houseType", member.getHouseType(), trimToNull(req.houseType()));
        recordChange(before, after, "presentAddressLine1", member.getPresentAddressLine1(), trimToNull(req.presentAddressLine1()));
        recordChange(before, after, "presentAddressLine2", member.getPresentAddressLine2(), trimToNull(req.presentAddressLine2()));
        recordChange(before, after, "presentPincode", member.getPresentPincode(), presentPincode);
        recordChange(before, after, "permanentAddressLine1", member.getPermanentAddressLine1(), trimToNull(req.permanentAddressLine1()));
        recordChange(before, after, "permanentAddressLine2", member.getPermanentAddressLine2(), trimToNull(req.permanentAddressLine2()));
        recordChange(before, after, "permanentPincode", member.getPermanentPincode(), permanentPincode);
        recordChange(before, after, "yearsAtAddress", member.getYearsAtAddress(), req.yearsAtAddress());
        recordChange(before, after, "monthlyIncome", member.getMonthlyIncome(), monthlyIncome);
        recordChange(before, after, "occupation", member.getOccupation(), occupation);
        recordChange(before, after, "occupationDetails", member.getOccupationDetails(), trimToNull(req.occupationDetails()));

        member.setMiddleName(trimToNull(req.middleName()));
        member.setFatherName(trimToNull(req.fatherName()));
        member.setMotherName(trimToNull(req.motherName()));
        member.setSpouseName(trimToNull(req.spouseName()));
        member.setGender(req.gender());
        member.setMaritalStatus(req.maritalStatus());
        member.setReligion(trimToNull(req.religion()));
        member.setCategory(trimToNull(req.category()));
        member.setSubCaste(trimToNull(req.subCaste()));
        member.setHouseType(trimToNull(req.houseType()));
        member.setPresentAddressLine1(trimToNull(req.presentAddressLine1()));
        member.setPresentAddressLine2(trimToNull(req.presentAddressLine2()));
        member.setPresentPincode(presentPincode);
        member.setPermanentAddressLine1(trimToNull(req.permanentAddressLine1()));
        member.setPermanentAddressLine2(trimToNull(req.permanentAddressLine2()));
        member.setPermanentPincode(permanentPincode);
        member.setYearsAtAddress(req.yearsAtAddress());
        member.setMonthlyIncome(monthlyIncome);
        member.setOccupation(occupation);
        member.setOccupationDetails(trimToNull(req.occupationDetails()));

        Nominee savedNominee = nomineeRepository.findByMemberId(id).orElse(null);
        if (nomReq != null) {
            if (savedNominee == null) {
                savedNominee = new Nominee();
                savedNominee.setMemberId(id);
            }
            recordChange(before, after, "nominee.name", savedNominee.getName(), nomReq.name().trim());
            recordChange(before, after, "nominee.relation", savedNominee.getRelation(), nomReq.relation().trim());
            recordChange(before, after, "nominee.relationOther", savedNominee.getRelationOther(), trimToNull(nomReq.relationOther()));
            recordChange(before, after, "nominee.fatherName", savedNominee.getFatherName(), trimToNull(nomReq.fatherName()));
            recordChange(before, after, "nominee.motherName", savedNominee.getMotherName(), trimToNull(nomReq.motherName()));
            recordChange(before, after, "nominee.spouseName", savedNominee.getSpouseName(), trimToNull(nomReq.spouseName()));
            recordChange(before, after, "nominee.dateOfBirth", savedNominee.getDateOfBirth(), nomReq.dateOfBirth());
            recordChange(before, after, "nominee.gender", savedNominee.getGender(), nomReq.gender());
            recordChange(before, after, "nominee.maritalStatus", savedNominee.getMaritalStatus(), nomReq.maritalStatus());
            recordChange(before, after, "nominee.occupationDetails", savedNominee.getOccupationDetails(), trimToNull(nomReq.occupationDetails()));
            recordChange(before, after, "nominee.phone", savedNominee.getPhone(), nomineePhone);
            recordChange(before, after, "nominee.addressLine1", savedNominee.getAddressLine1(), trimToNull(nomReq.addressLine1()));
            recordChange(before, after, "nominee.addressLine2", savedNominee.getAddressLine2(), trimToNull(nomReq.addressLine2()));
            recordChange(before, after, "nominee.pincode", savedNominee.getPincode(), nomineePincode);

            savedNominee.setName(nomReq.name().trim());
            savedNominee.setRelation(nomReq.relation().trim());
            savedNominee.setRelationOther(trimToNull(nomReq.relationOther()));
            savedNominee.setFatherName(trimToNull(nomReq.fatherName()));
            savedNominee.setMotherName(trimToNull(nomReq.motherName()));
            savedNominee.setSpouseName(trimToNull(nomReq.spouseName()));
            savedNominee.setDateOfBirth(nomReq.dateOfBirth());
            savedNominee.setGender(nomReq.gender());
            savedNominee.setMaritalStatus(nomReq.maritalStatus());
            savedNominee.setOccupationDetails(trimToNull(nomReq.occupationDetails()));
            savedNominee.setPhone(nomineePhone);
            savedNominee.setAddressLine1(trimToNull(nomReq.addressLine1()));
            savedNominee.setAddressLine2(trimToNull(nomReq.addressLine2()));
            savedNominee.setPincode(nomineePincode);
            savedNominee = nomineeRepository.saveAndFlush(savedNominee);
        }

        Member saved = memberRepository.saveAndFlush(member);
        if (!after.isEmpty()) {
            auditLogService.record(new AuditEvent(
                "sn_group", "member", saved.getId(), AuditAction.UPDATE,
                nestNomineeAudit(before), nestNomineeAudit(after), null));
        }
        return mapper.toResponse(saved, savedNominee);
    }

    @Transactional
    public MemberResponse updateIdentity(Long id, MemberIdentityRequest req) {
        Member member = loadInViewScope(id);
        assertActionScope(MemberPermissions.EDIT_IDENTITY, member);

        String reason = requireReason(req.reason());
        checkVersion(member, req.version());

        String newFirstName = trimToNull(req.firstName());
        String newLastName = trimToNull(req.lastName());
        boolean clearLastName = Boolean.TRUE.equals(req.clearLastName());
        LocalDate newDob = req.dateOfBirth();
        String newAadhaar = trimToNull(req.aadhaarNumber()) == null ? null : IdentityRules.normalizeAadhaar(req.aadhaarNumber());
        String newPhone = trimToNull(req.phone()) == null ? null : IdentityRules.normalizePhone(req.phone());
        String newPan = trimToNull(req.panNumber()) == null ? null : IdentityRules.normalizePan(req.panNumber());
        boolean clearPan = Boolean.TRUE.equals(req.clearPan());
        String newNomineeAadhaar = trimToNull(req.nomineeAadhaarNumber()) == null ? null : IdentityRules.normalizeAadhaar(req.nomineeAadhaarNumber());
        String newNomineePan = trimToNull(req.nomineePanNumber()) == null ? null : IdentityRules.normalizePan(req.nomineePanNumber());
        boolean clearNomineePan = Boolean.TRUE.equals(req.clearNomineePan());

        if (newFirstName == null && newLastName == null && !clearLastName && newDob == null
                && newAadhaar == null && newPhone == null && newPan == null && !clearPan
                && newNomineeAadhaar == null && newNomineePan == null && !clearNomineePan) {
            throw new RuleViolationException("NOTHING_TO_CHANGE", "Provide at least one identity field to update");
        }

        Nominee nominee = nomineeRepository.findByMemberId(id).orElse(null);
        if ((newNomineeAadhaar != null || newNomineePan != null || clearNomineePan) && nominee == null) {
            throw new RuleViolationException("NOMINEE_REQUIRED", "Member does not have a nominee yet");
        }

        List<FieldValidationError> errors = new ArrayList<>();
        LocalDate today = AppTime.today(clock);
        String effectiveMemberAadhaar = newAadhaar != null ? newAadhaar : member.getAadhaarNumber();
        String effectiveNomineeAadhaar = newNomineeAadhaar != null
            ? newNomineeAadhaar
            : (nominee == null ? null : nominee.getAadhaarNumber());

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
                "Member must be at least 18 years old"));
        }
        if (newNomineeAadhaar != null && !IdentityRules.isValidAadhaar(newNomineeAadhaar)) {
            errors.add(new FieldValidationError("nomineeAadhaarNumber", "INVALID_AADHAAR",
                "Check the nominee Aadhaar number; it is not valid"));
        }
        // Rule 13 applies to new values only: an untouched migrated pair must not block unrelated identity fixes.
        boolean aadhaarTouched = newAadhaar != null || newNomineeAadhaar != null;
        if (aadhaarTouched && effectiveMemberAadhaar != null && effectiveMemberAadhaar.equals(effectiveNomineeAadhaar)) {
            String field = newNomineeAadhaar != null ? "nomineeAadhaarNumber" : "aadhaarNumber";
            errors.add(new FieldValidationError(field, "NOMINEE_SELF_AADHAAR",
                "Nominee Aadhaar cannot match member Aadhaar"));
        }
        if (newNomineePan != null && !IdentityRules.isValidPan(newNomineePan)) {
            errors.add(new FieldValidationError("nomineePanNumber", "INVALID_PAN",
                "Nominee PAN must match AAAAA9999A"));
        }
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        if (newAadhaar != null) {
            checkAadhaarUniqueness(id, newAadhaar);
        }

        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        if (newFirstName != null) {
            recordChange(before, after, "firstName", member.getFirstName(), newFirstName);
            member.setFirstName(newFirstName);
        }
        if (clearLastName) {
            recordChange(before, after, "lastName", member.getLastName(), null);
            member.setLastName(null);
        } else if (newLastName != null) {
            recordChange(before, after, "lastName", member.getLastName(), newLastName);
            member.setLastName(newLastName);
        }
        if (newDob != null) {
            recordChange(before, after, "dateOfBirth", member.getDateOfBirth(), newDob);
            member.setDateOfBirth(newDob);
        }
        if (newAadhaar != null) {
            recordChange(before, after, "aadhaarNumber", member.getAadhaarNumber(), newAadhaar);
            member.setAadhaarNumber(newAadhaar);
        }
        if (newPhone != null) {
            recordChange(before, after, "phone", member.getPhone(), newPhone);
            member.setPhone(newPhone);
        }
        if (clearPan) {
            recordChange(before, after, "panNumber", member.getPanNumber(), null);
            member.setPanNumber(null);
        } else if (newPan != null) {
            recordChange(before, after, "panNumber", member.getPanNumber(), newPan);
            member.setPanNumber(newPan);
        }

        boolean nomineeTouched = false;
        if (nominee != null) {
            if (newNomineeAadhaar != null) {
                recordChange(before, after, "nominee.aadhaarNumber", nominee.getAadhaarNumber(), newNomineeAadhaar);
                nominee.setAadhaarNumber(newNomineeAadhaar);
                nomineeTouched = true;
            }
            if (clearNomineePan) {
                recordChange(before, after, "nominee.panNumber", nominee.getPanNumber(), null);
                nominee.setPanNumber(null);
                nomineeTouched = true;
            } else if (newNomineePan != null) {
                recordChange(before, after, "nominee.panNumber", nominee.getPanNumber(), newNomineePan);
                nominee.setPanNumber(newNomineePan);
                nomineeTouched = true;
            }
        }

        if (member.isNeedsReview()
                && IdentityRules.isValidAadhaar(member.getAadhaarNumber())
                && IdentityRules.isValidPhone(member.getPhone())
                && member.getDateOfBirth() != null) {
            recordChange(before, after, "needsReview", true, false);
            member.setNeedsReview(false);
        }

        Member saved = saveAndFlushMappingConflicts(member, member.getAadhaarNumber());
        if (nomineeTouched && nominee != null) {
            nominee = nomineeRepository.saveAndFlush(nominee);
        }
        if (!after.isEmpty()) {
            auditLogService.record(new AuditEvent(
                "sn_group", "member", saved.getId(), AuditAction.UPDATE,
                nestNomineeAudit(before), nestNomineeAudit(after), reason));
        }
        return mapper.toResponse(saved, nominee);
    }

    @Transactional
    public MemberResponse changeStatus(Long id, MemberStatusRequest req) {
        Member member = loadInViewScope(id);
        assertActionScope(MemberPermissions.STATUS, member);

        String reason = requireReason(req.reason());
        checkVersion(member, req.version());

        if (member.getStatus() == req.status()) {
            throw new RuleViolationException("STATUS_UNCHANGED", "Member already has status " + req.status());
        }

        Map<String, Object> before = Map.of("status", member.getStatus().name());
        Map<String, Object> after = Map.of("status", req.status().name());

        member.setStatus(req.status());
        member.setStatusReason(reason);
        member.setStatusChangedAt(AppTime.now(clock));
        member.setStatusChangedBy(CurrentUsers.require().userId());

        Member saved = memberRepository.saveAndFlush(member);
        auditLogService.record(new AuditEvent(
            "sn_group", "member", saved.getId(), AuditAction.STATUS, before, after, reason));
        Nominee nominee = nomineeRepository.findByMemberId(id).orElse(null);
        return mapper.toResponse(saved, nominee);
    }

    Member loadInViewScope(Long id) {
        if (!CurrentUsers.require().hasAction(MemberPermissions.VIEW)) {
            throw new NotFoundException("Member", id);
        }
        Specification<Member> spec = ScopeSpecifications.<Member>of(
                DataScopes.filter(MemberPermissions.VIEW), "branchId", MemberScope::own)
            .and((root, query, cb) -> cb.equal(root.get("id"), id));
        return memberRepository.findOne(spec)
            .orElseThrow(() -> new NotFoundException("Member", id));
    }

    void assertActionScope(String permissionCode, Member member) {
        Specification<Member> spec = ScopeSpecifications.<Member>of(
                DataScopes.filter(permissionCode), "branchId", MemberScope::own)
            .and((root, query, cb) -> cb.equal(root.get("id"), member.getId()));
        if (memberRepository.findOne(spec).isEmpty()) {
            throw new AccessDeniedException("Member is outside scope for " + permissionCode);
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

    private void validateNomineeCreate(
        NomineeCreateRequest nominee,
        String nomineeAadhaar,
        String nomineePhone,
        String nomineePan,
        String nomineePincode,
        String memberAadhaar,
        LocalDate today,
        List<FieldValidationError> errors
    ) {
        if (!lookupService.exists("RELATION", nominee.relation().trim())) {
            errors.add(new FieldValidationError("nominee.relation", "UNKNOWN_RELATION",
                "Nominee relation is not active"));
        }
        if (nominee.dateOfBirth().isAfter(today)) {
            errors.add(new FieldValidationError("nominee.dateOfBirth", "FUTURE_DATE",
                "Nominee date of birth cannot be in the future"));
        }
        if (!IdentityRules.isValidPhone(nomineePhone)) {
            errors.add(new FieldValidationError("nominee.phone", "INVALID_PHONE",
                "Nominee phone must be 10 digits starting with 6-9"));
        }
        if (!IdentityRules.isValidAadhaar(nomineeAadhaar)) {
            errors.add(new FieldValidationError("nominee.aadhaarNumber", "INVALID_AADHAAR",
                "Check the nominee Aadhaar number; it is not valid"));
        } else if (nomineeAadhaar.equals(memberAadhaar)) {
            errors.add(new FieldValidationError("nominee.aadhaarNumber", "NOMINEE_SELF_AADHAAR",
                "Nominee Aadhaar cannot match member Aadhaar"));
        }
        if (nomineePan != null && !IdentityRules.isValidPan(nomineePan)) {
            errors.add(new FieldValidationError("nominee.panNumber", "INVALID_PAN",
                "Nominee PAN must match AAAAA9999A"));
        }
        if (nomineePincode != null && !IdentityRules.isValidPincode(nomineePincode)) {
            errors.add(new FieldValidationError("nominee.pincode", "INVALID_PINCODE",
                "Nominee pincode must be 6 digits starting with 1-9"));
        }
    }

    private void checkAadhaarUniqueness(Long excludeId, String aadhaar) {
        if (aadhaar != null) {
            memberRepository.findByAadhaarNumber(aadhaar)
                .filter(existing -> !existing.getId().equals(excludeId))
                .ifPresent(existing -> {
                    throw duplicateConflict("AADHAAR_EXISTS", "Aadhaar already registered", existing);
                });
        }
    }

    private Member saveAndFlushMappingConflicts(Member member, String aadhaar) {
        try {
            return memberRepository.saveAndFlush(member);
        } catch (DataIntegrityViolationException ex) {
            entityManager.clear();
            String message = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
            if (message.contains("uk_member_aadhaar")) {
                Optional<Member> existing = aadhaar == null ? Optional.empty() : readInNewTx(
                    () -> memberRepository.findByAadhaarNumber(aadhaar));
                throw existing
                    .map(m -> duplicateConflict("AADHAAR_EXISTS", "Aadhaar already registered", m))
                    .orElseGet(() -> new ConflictException("AADHAAR_EXISTS", "Aadhaar already registered"));
            }
            throw ex;
        }
    }

    private <T> T readInNewTx(Supplier<T> reader) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setReadOnly(true);
        return tx.execute(status -> reader.get());
    }

    private ConflictException duplicateConflict(String code, String message, Member existing) {
        String branchName = branchReadService.nameOf(existing.getBranchId()).orElse("");
        return new ConflictException(code, message, Map.of(
            "memberNumber", existing.getMemberNumber(),
            "branchName", branchName));
    }

    private static void checkVersion(Member member, Long expectedVersion) {
        if (!Objects.equals(member.getVersion(), expectedVersion)) {
            throw new ConflictException("CONFLICT", "Member was modified by another user; reload and try again");
        }
    }

    private static void recordChange(
        Map<String, Object> before, Map<String, Object> after, String field, Object oldVal, Object newVal
    ) {
        if (!Objects.equals(oldVal, newVal)) {
            before.put(field, oldVal);
            after.put(field, newVal);
        }
    }

    private static Map<String, Object> nestNomineeAudit(Map<String, Object> flat) {
        Map<String, Object> root = new LinkedHashMap<>();
        Map<String, Object> nominee = new LinkedHashMap<>();
        flat.forEach((k, v) -> {
            if (k.startsWith("nominee.")) {
                nominee.put(k.substring("nominee.".length()), v);
            } else {
                root.put(k, v);
            }
        });
        if (!nominee.isEmpty()) {
            root.put("nominee", nominee);
        }
        return root;
    }

    private static Map<String, Object> snapshot(Member m, Nominee n) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("memberNumber", m.getMemberNumber());
        map.put("firstName", m.getFirstName());
        map.put("lastName", m.getLastName());
        map.put("aadhaarNumber", m.getAadhaarNumber());
        map.put("panNumber", m.getPanNumber());
        map.put("phone", m.getPhone());
        map.put("dateOfBirth", m.getDateOfBirth());
        map.put("branchId", m.getBranchId());
        map.put("status", m.getStatus().name());
        if (n != null) {
            Map<String, Object> nom = new LinkedHashMap<>();
            nom.put("name", n.getName());
            nom.put("relation", n.getRelation());
            nom.put("dateOfBirth", n.getDateOfBirth());
            nom.put("phone", n.getPhone());
            nom.put("aadhaarNumber", n.getAadhaarNumber());
            nom.put("panNumber", n.getPanNumber());
            map.put("nominee", nom);
        }
        return map;
    }

    private static BigDecimal normalizeIncome(BigDecimal raw) {
        return raw == null ? null : raw.setScale(2, RoundingMode.HALF_UP);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

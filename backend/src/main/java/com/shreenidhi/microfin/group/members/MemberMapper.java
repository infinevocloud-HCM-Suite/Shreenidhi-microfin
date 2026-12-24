package com.shreenidhi.microfin.group.members;

import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.text.Mask;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.core.settings.api.LookupValueDto;
import com.shreenidhi.microfin.group.members.api.MemberListRow;
import com.shreenidhi.microfin.group.members.api.MemberResponse;
import com.shreenidhi.microfin.group.members.api.MemberSummary;
import com.shreenidhi.microfin.group.members.api.NomineeResponse;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.Nominee;
import java.util.Collections;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Maps {@link Member} and {@link Nominee} entities to API DTOs with permission-aware Aadhaar/PAN masking. */
@Component
@RequiredArgsConstructor
class MemberMapper {

    private final BranchReadService branchReadService;
    private final LookupService lookupService;

    boolean canViewFullId() {
        return CurrentUsers.find()
            .map(u -> u.hasAction(MemberPermissions.VIEW_FULL_ID))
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

    MemberResponse toResponse(Member m, Nominee n) {
        boolean fullId = canViewFullId();
        String branchName = branchReadService.nameOf(m.getBranchId()).orElse(null);
        String occupationLabel = resolveLookupLabel("OCCUPATION", m.getOccupation());
        NomineeResponse nomineeResponse = toNomineeResponse(n, fullId);

        return new MemberResponse(
            m.getId(),
            m.getMemberNumber(),
            m.getFirstName(),
            m.getMiddleName(),
            m.getLastName(),
            m.displayName(),
            m.getFatherName(),
            m.getMotherName(),
            m.getSpouseName(),
            m.getDateOfBirth(),
            m.getGender(),
            m.getMaritalStatus(),
            m.getReligion(),
            m.getCategory(),
            m.getSubCaste(),
            m.getPhone(),
            maskOrFullAadhaar(m.getAadhaarNumber(), fullId),
            maskOrFullPan(m.getPanNumber(), fullId),
            m.getHouseType(),
            m.getPresentAddressLine1(),
            m.getPresentAddressLine2(),
            m.getPresentPincode(),
            m.getPermanentAddressLine1(),
            m.getPermanentAddressLine2(),
            m.getPermanentPincode(),
            m.getYearsAtAddress(),
            m.getMonthlyIncome(),
            m.getOccupation(),
            occupationLabel,
            m.getOccupationDetails(),
            m.getBranchId(),
            branchName,
            m.getStatus(),
            m.getStatusReason(),
            m.isNeedsReview(),
            m.getVersion(),
            m.getCreatedAt(),
            nomineeResponse
        );
    }

    NomineeResponse toNomineeResponse(Nominee n, boolean fullId) {
        if (n == null) {
            return null;
        }
        return new NomineeResponse(
            n.getId(),
            n.getName(),
            n.getRelation(),
            resolveLookupLabel("RELATION", n.getRelation()),
            n.getRelationOther(),
            n.getFatherName(),
            n.getMotherName(),
            n.getSpouseName(),
            n.getDateOfBirth(),
            n.getGender(),
            n.getMaritalStatus(),
            n.getOccupationDetails(),
            n.getPhone(),
            maskOrFullAadhaar(n.getAadhaarNumber(), fullId),
            maskOrFullPan(n.getPanNumber(), fullId),
            n.getAddressLine1(),
            n.getAddressLine2(),
            n.getPincode()
        );
    }

    MemberListRow toListRow(Member m, Map<Long, String> branchNames, long activeLoans, boolean fullId) {
        return new MemberListRow(
            m.getId(),
            m.getMemberNumber(),
            m.displayName(),
            m.getPhone(),
            maskOrFullAadhaar(m.getAadhaarNumber(), fullId),
            branchNames.get(m.getBranchId()),
            m.getStatus(),
            m.isNeedsReview(),
            activeLoans
        );
    }

    MemberSummary toSummary(Member m, String branchName, long activeLoans, long totalLoans, boolean fullId) {
        return new MemberSummary(
            m.getId(),
            m.getMemberNumber(),
            m.displayName(),
            m.getPhone(),
            maskOrFullAadhaar(m.getAadhaarNumber(), fullId),
            m.getBranchId(),
            branchName,
            m.getStatus(),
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

    private String resolveLookupLabel(String typeCode, String code) {
        if (code == null) {
            return null;
        }
        return lookupLabels(typeCode).getOrDefault(code, code);
    }
}

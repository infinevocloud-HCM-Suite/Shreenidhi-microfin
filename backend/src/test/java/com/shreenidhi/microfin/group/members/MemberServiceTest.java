package com.shreenidhi.microfin.group.members;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.group.members.api.MemberCreateRequest;
import com.shreenidhi.microfin.group.members.api.MemberIdentityRequest;
import com.shreenidhi.microfin.group.members.api.MemberStatusRequest;
import com.shreenidhi.microfin.group.members.api.MemberUpdateRequest;
import com.shreenidhi.microfin.group.members.api.NomineeCreateRequest;
import com.shreenidhi.microfin.group.members.api.NomineeUpdateRequest;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberGender;
import com.shreenidhi.microfin.group.members.domain.MemberMaritalStatus;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.group.members.domain.MemberStatus;
import com.shreenidhi.microfin.group.members.domain.Nominee;
import com.shreenidhi.microfin.group.members.domain.NomineeRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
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
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;

/** Unit tests U1–U6 for {@link MemberService}. */
class MemberServiceTest {

    private static final String VALID_AADHAAR = "234567890124";
    private static final String VALID_NOMINEE_AADHAAR = "345678901238";

    private MemberRepository memberRepository;
    private NomineeRepository nomineeRepository;
    private BranchReadService branchReadService;
    private LookupService lookupService;
    private NumberGenerator numberGenerator;
    private AuditLogService auditLogService;
    private MemberService service;

    @BeforeEach
    void setUp() {
        memberRepository = mock(MemberRepository.class);
        nomineeRepository = mock(NomineeRepository.class);
        branchReadService = mock(BranchReadService.class);
        lookupService = mock(LookupService.class);
        numberGenerator = mock(NumberGenerator.class);
        auditLogService = mock(AuditLogService.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-24T06:00:00Z"), AppTime.IST);
        MemberMapper mapper = new MemberMapper(branchReadService, lookupService);
        service = new MemberService(
            memberRepository, nomineeRepository, branchReadService, lookupService,
            numberGenerator, auditLogService, mapper, clock,
            mock(EntityManager.class), mock(PlatformTransactionManager.class)
        );
        AccessClaims claims = new AccessClaims(
            1L, LoanType.GROUP, Set.of(1L),
            Map.of(
                MemberPermissions.VIEW, DataScope.ALL,
                MemberPermissions.CREATE, DataScope.ALL,
                MemberPermissions.EDIT, DataScope.ALL,
                MemberPermissions.EDIT_IDENTITY, DataScope.ALL,
                MemberPermissions.STATUS, DataScope.ALL
            )
        );
        SecurityContextHolder.getContext().setAuthentication(
            AccessAuthentications.from(claims, "staff", "Staff"));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test // U1
    void createCollectsValidationErrorsIncludingUnderAgeAndWrongBranchType() {
        when(branchReadService.activeBranchIds(List.of(RoleLoanType.GROUP, RoleLoanType.BOTH)))
            .thenReturn(List.of());
        when(lookupService.exists("RELATION", "BAD")).thenReturn(false);

        MemberCreateRequest req = new MemberCreateRequest(
            99L, "Asha", null, "Rao", null, null, null,
            LocalDate.of(2012, 1, 1), MemberGender.FEMALE, MemberMaritalStatus.MARRIED,
            null, null, null, "5123456789", "123456789012", "BADPAN",
            null, "12 MG Road", null, "060001", null, null, null,
            null, new BigDecimal("-10"), null, null,
            new NomineeCreateRequest("Ravi", "BAD", LocalDate.of(2030, 1, 1), "12345", "123456789012",
                null, null, null, null, null, null, null, null, null, null, null)
        );

        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> {
                var errors = ((FieldValidationException) ex).getErrors();
                assertThat(errors).extracting("field")
                    .contains("branchId", "aadhaarNumber", "phone", "panNumber", "presentPincode",
                        "monthlyIncome", "dateOfBirth", "nominee.relation", "nominee.dateOfBirth",
                        "nominee.phone", "nominee.aadhaarNumber");
            });
    }

    @Test // U2
    void createRejectsNomineeWithSameAadhaarAsMember() {
        when(branchReadService.activeBranchIds(List.of(RoleLoanType.GROUP, RoleLoanType.BOTH)))
            .thenReturn(List.of(1L));
        when(lookupService.exists("RELATION", "SPOUSE")).thenReturn(true);

        MemberCreateRequest req = new MemberCreateRequest(
            1L, "Asha", null, "Rao", null, null, null,
            LocalDate.of(1995, 5, 1), MemberGender.FEMALE, MemberMaritalStatus.MARRIED,
            null, null, null, "9876543210", VALID_AADHAAR, "ABCDE1234F",
            null, "12 MG Road", null, "560001", null, null, null,
            null, new BigDecimal("15000"), null, null,
            new NomineeCreateRequest("Ravi", "SPOUSE", LocalDate.of(1992, 3, 10), "9876543211", VALID_AADHAAR,
                null, null, null, null, null, null, null, null, null, null, null)
        );

        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
                .anySatisfy(e -> assertThat(e.code()).isEqualTo("NOMINEE_SELF_AADHAAR")));
    }

    @Test // U3
    void createRejectsDuplicateAadhaarWithoutGeneratingNumber() {
        when(branchReadService.activeBranchIds(List.of(RoleLoanType.GROUP, RoleLoanType.BOTH)))
            .thenReturn(List.of(1L));
        when(lookupService.exists("RELATION", "SPOUSE")).thenReturn(true);

        Member existing = new Member();
        existing.setId(50L);
        existing.setMemberNumber("G01/26-27/00001");
        existing.setBranchId(1L);
        when(memberRepository.findByAadhaarNumber(VALID_AADHAAR)).thenReturn(Optional.of(existing));
        when(branchReadService.nameOf(1L)).thenReturn(Optional.of("Main Branch"));

        MemberCreateRequest req = new MemberCreateRequest(
            1L, "Asha", null, "Rao", null, null, null,
            LocalDate.of(1995, 5, 1), MemberGender.FEMALE, MemberMaritalStatus.MARRIED,
            null, null, null, "9876543210", VALID_AADHAAR, "ABCDE1234F",
            null, "12 MG Road", null, "560001", null, null, null,
            null, null, null, null,
            new NomineeCreateRequest("Ravi", "SPOUSE", LocalDate.of(1992, 3, 10), "9876543211", VALID_NOMINEE_AADHAAR,
                null, null, null, null, null, null, null, null, null, null, null)
        );

        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ConflictException.class)
            .satisfies(ex -> assertThat(((ConflictException) ex).getCode()).isEqualTo("AADHAAR_EXISTS"));
        verify(numberGenerator, never()).next(NumberKind.MEMBER, LoanType.GROUP, 1L, LocalDate.of(2026, 12, 24));
    }

    @Test // U4
    @SuppressWarnings("unchecked")
    void updateChecksVersionEvenOnNomineeOnlyEdit() {
        Member m = new Member();
        m.setId(10L);
        m.setBranchId(1L);
        m.setVersion(2L);
        when(memberRepository.findOne(any(Specification.class))).thenReturn(Optional.of(m));

        MemberUpdateRequest req = new MemberUpdateRequest(
            1L, null, null, null, null, MemberGender.FEMALE, null,
            null, null, null, null, "Addr", null, "560001",
            null, null, null, null, null, null, null,
            new NomineeUpdateRequest("Ravi", "SPOUSE", null, null, null, null,
                LocalDate.of(1992, 3, 10), null, null, null, "9876543211", null, null, null)
        );

        assertThatThrownBy(() -> service.update(10L, req))
            .isInstanceOf(ConflictException.class)
            .satisfies(ex -> assertThat(((ConflictException) ex).getCode()).isEqualTo("CONFLICT"));
    }

    @Test // U5
    @SuppressWarnings("unchecked")
    void updateIdentityClearsFlagsAndUpdatesNomineeWithAudit() {
        Member m = new Member();
        m.setId(10L);
        m.setBranchId(1L);
        m.setFirstName("Asha");
        m.setLastName("Wrong");
        m.setDateOfBirth(LocalDate.of(1995, 5, 1));
        m.setAadhaarNumber(VALID_AADHAAR);
        m.setPhone("9876543210");
        m.setPanNumber("ABCDE1234F");
        m.setNeedsReview(true);
        m.setVersion(0L);

        Nominee nom = new Nominee();
        nom.setId(20L);
        nom.setMemberId(10L);
        nom.setAadhaarNumber(VALID_NOMINEE_AADHAAR);

        when(memberRepository.findOne(any(Specification.class))).thenReturn(Optional.of(m));
        when(nomineeRepository.findByMemberId(10L)).thenReturn(Optional.of(nom));
        when(memberRepository.saveAndFlush(any(Member.class))).thenAnswer(inv -> inv.getArgument(0));
        when(nomineeRepository.saveAndFlush(any(Nominee.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> service.updateIdentity(
            10L, new MemberIdentityRequest(0L, null, null, null, null, null, null, null, null, null, null, null, "Fix data")))
            .isInstanceOf(RuleViolationException.class)
            .satisfies(ex -> assertThat(((RuleViolationException) ex).getCode()).isEqualTo("NOTHING_TO_CHANGE"));

        service.updateIdentity(
            10L, new MemberIdentityRequest(0L, null, null, true, null, null, null, null, true,
                null, "FGHIJ5678K", null, "Cleared wrong PAN and last name"));
        assertThat(m.getLastName()).isNull();
        assertThat(m.getPanNumber()).isNull();
        assertThat(m.isNeedsReview()).isFalse();
        assertThat(nom.getPanNumber()).isEqualTo("FGHIJ5678K");
        verify(auditLogService).record(any());
    }

    @Test // U5 (review): self-Aadhaar rule applies to new values only, so a migrated bad pair does not block a phone fix
    @SuppressWarnings("unchecked")
    void updateIdentityAllowsUnrelatedFixWhenMigratedNomineeAadhaarEqualsMember() {
        Member m = new Member();
        m.setId(10L);
        m.setBranchId(1L);
        m.setFirstName("Asha");
        m.setDateOfBirth(LocalDate.of(1995, 5, 1));
        m.setAadhaarNumber(VALID_AADHAAR);
        m.setPhone("9876543210");
        m.setVersion(0L);

        Nominee nom = new Nominee();
        nom.setId(20L);
        nom.setMemberId(10L);
        nom.setAadhaarNumber(VALID_AADHAAR); // migrated row: same as member

        when(memberRepository.findOne(any(Specification.class))).thenReturn(Optional.of(m));
        when(nomineeRepository.findByMemberId(10L)).thenReturn(Optional.of(nom));
        when(memberRepository.saveAndFlush(any(Member.class))).thenAnswer(inv -> inv.getArgument(0));

        service.updateIdentity(
            10L, new MemberIdentityRequest(0L, null, null, null, null, null, "9876543299", null, null,
                null, null, null, "Corrected phone number"));
        assertThat(m.getPhone()).isEqualTo("9876543299");

        // But supplying the same Aadhaar for the nominee is still refused.
        assertThatThrownBy(() -> service.updateIdentity(
            10L, new MemberIdentityRequest(0L, null, null, null, null, null, null, null, null,
                VALID_AADHAAR, null, null, "Set nominee Aadhaar")))
            .isInstanceOf(FieldValidationException.class);
    }

    @Test // U6
    @SuppressWarnings("unchecked")
    void changeStatusRejectsSameStatusAndShortReason() {
        Member m = new Member();
        m.setId(10L);
        m.setBranchId(1L);
        m.setStatus(MemberStatus.ACTIVE);
        m.setVersion(0L);
        when(memberRepository.findOne(any(Specification.class))).thenReturn(Optional.of(m));

        assertThatThrownBy(() -> service.changeStatus(
            10L, new MemberStatusRequest(0L, MemberStatus.ACTIVE, "No change")))
            .isInstanceOf(RuleViolationException.class)
            .satisfies(ex -> assertThat(((RuleViolationException) ex).getCode()).isEqualTo("STATUS_UNCHANGED"));

        assertThatThrownBy(() -> service.changeStatus(
            10L, new MemberStatusRequest(0L, MemberStatus.BLACKLISTED, "bad")))
            .isInstanceOf(RuleViolationException.class)
            .satisfies(ex -> assertThat(((RuleViolationException) ex).getCode()).isEqualTo("REASON_REQUIRED"));
    }
}

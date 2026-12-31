package com.shreenidhi.microfin.group.centres;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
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
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.centres.api.CentreCreateRequest;
import com.shreenidhi.microfin.group.centres.api.CentreSizeRequestCreate;
import com.shreenidhi.microfin.group.centres.api.CentreSizeRequestDecision;
import com.shreenidhi.microfin.group.centres.api.CentreStatusRequest;
import com.shreenidhi.microfin.group.centres.domain.Centre;
import com.shreenidhi.microfin.group.centres.domain.CentreAgentRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreMemberRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreSizeRequest;
import com.shreenidhi.microfin.group.centres.domain.CentreSizeRequestRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import com.shreenidhi.microfin.group.centres.domain.SizeRequestStatus;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit tests U1–U2 for {@link CentreService}. */
class CentreServiceTest {

    private CentreRepository centreRepository;
    private CentreAgentRepository centreAgentRepository;
    private CentreMemberRepository centreMemberRepository;
    private CentreSizeRequestRepository sizeRequestRepository;
    private BranchReadService branchReadService;
    private StaffReadService staffReadService;
    private AppSettings appSettings;
    private CentreService service;

    @BeforeEach
    void setUp() {
        centreRepository = mock(CentreRepository.class);
        centreAgentRepository = mock(CentreAgentRepository.class);
        centreMemberRepository = mock(CentreMemberRepository.class);
        sizeRequestRepository = mock(CentreSizeRequestRepository.class);
        MemberRepository memberRepository = mock(MemberRepository.class);
        GroupLoanAccountRepository groupLoanAccountRepository = mock(GroupLoanAccountRepository.class);
        branchReadService = mock(BranchReadService.class);
        staffReadService = mock(StaffReadService.class);
        appSettings = mock(AppSettings.class);
        NumberGenerator numberGenerator = mock(NumberGenerator.class);
        AuditLogService auditLogService = mock(AuditLogService.class);
        CentreQueryService queryService = mock(CentreQueryService.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-29T06:00:00Z"), AppTime.IST);

        service = new CentreService(
            centreRepository, centreAgentRepository, centreMemberRepository, sizeRequestRepository,
            memberRepository, groupLoanAccountRepository, mock(GroupApplicationRepository.class),
            branchReadService, staffReadService,
            appSettings, numberGenerator, auditLogService, queryService, clock);

        AccessClaims claims = new AccessClaims(10L, LoanType.GROUP, Set.of(1L), Map.of(
            CentrePermissions.CREATE, DataScope.BRANCH,
            CentrePermissions.EDIT, DataScope.BRANCH,
            CentrePermissions.SIZE_REQUEST, DataScope.BRANCH,
            CentrePermissions.SIZE_APPROVE, DataScope.BRANCH
        ));
        SecurityContextHolder.getContext().setAuthentication(
            AccessAuthentications.from(claims, "staff10", "Staff 10"));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test // U1
    void createRejectsInvalidBoundsAndIneligibleAgent() {
        when(branchReadService.activeBranchIds(List.of(RoleLoanType.GROUP, RoleLoanType.BOTH)))
            .thenReturn(List.of(1L));
        when(staffReadService.holdsPermissionInBranch(20L, LoanType.GROUP, CentrePermissions.HOLD, 1L))
            .thenReturn(false);

        CentreCreateRequest req = new CentreCreateRequest(
            1L, "Shanti Nagar", MeetingDay.SAT, null, null, 20L, 5, 3);

        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> {
                var errors = ((FieldValidationException) ex).getErrors();
                assertThat(errors).extracting("code")
                    .containsExactlyInAnyOrder("AGENT_NOT_ELIGIBLE", "INVALID_CENTRE_SIZE");
            });
    }

    @Test // U1
    void changeStatusRejectsUnchangedAndClosedWithMembers() {
        Centre active = new Centre();
        active.setId(5L);
        active.setBranchId(1L);
        active.setStatus(CentreStatus.ACTIVE);
        when(centreRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(active));
        when(centreMemberRepository.existsByCentreIdAndLeftOnIsNull(5L)).thenReturn(true);

        assertThatThrownBy(() -> service.changeStatus(5L, new CentreStatusRequest(CentreStatus.ACTIVE, "same")))
            .isInstanceOf(RuleViolationException.class)
            .hasMessageContaining("already ACTIVE");

        assertThatThrownBy(() -> service.changeStatus(5L, new CentreStatusRequest(CentreStatus.CLOSED, "closing")))
            .isInstanceOf(ConflictException.class)
            .hasMessageContaining("Remove all active members");
    }

    @Test // U2
    void sizeRequestRejectsNonIncreasingSizeAndMissingRejectionRemarks() {
        Centre active = new Centre();
        active.setId(5L);
        active.setBranchId(1L);
        active.setMaxMembers(10);
        active.setStatus(CentreStatus.ACTIVE);
        when(centreRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(active));

        assertThatThrownBy(() -> service.requestSizeIncrease(5L, new CentreSizeRequestCreate(10, "Need more")))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
                .extracting("code").containsExactly("INVALID_REQUESTED_SIZE"));

        CentreSizeRequest pending = new CentreSizeRequest();
        pending.setId(9L);
        pending.setCentreId(5L);
        pending.setStatus(SizeRequestStatus.PENDING);
        when(sizeRequestRepository.findById(9L)).thenReturn(Optional.of(pending));
        when(sizeRequestRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> service.rejectSizeRequest(9L, new CentreSizeRequestDecision("no")))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
                .extracting("code").containsExactly("REMARKS_REQUIRED"));
    }
}

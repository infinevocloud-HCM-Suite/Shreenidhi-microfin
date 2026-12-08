package com.shreenidhi.microfin.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.pipeline.api.StageView;
import com.shreenidhi.microfin.core.pipeline.domain.Stage;
import com.shreenidhi.microfin.core.pipeline.domain.StageEvent;
import com.shreenidhi.microfin.core.pipeline.domain.StageEventRepository;
import com.shreenidhi.microfin.core.pipeline.domain.StageRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit tests for {@link StageEngine} barrier, status transitions, and permission code naming (U4–U6). */
class StageEngineTest {

    private StageRepository stageRepository;
    private StageEventRepository stageEventRepository;
    private InMemoryStageSubjectPort businessPort;
    private InMemoryStageSubjectPort groupPort;
    private StageEngine stageEngine;

    @BeforeEach
    void setup() {
        stageRepository = mock(StageRepository.class);
        stageEventRepository = mock(StageEventRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), AppTime.IST);

        List<Stage> business = StageListTest.businessStages(true);
        List<Stage> group = StageListTest.groupStages();
        when(stageRepository.findByLoanTypeOrderBySortOrderAsc(LoanType.BUSINESS)).thenReturn(business);
        when(stageRepository.findByLoanTypeOrderBySortOrderAsc(LoanType.GROUP)).thenReturn(group);
        for (Stage s : business) {
            when(stageRepository.findByLoanTypeAndCode(LoanType.BUSINESS, s.getCode())).thenReturn(Optional.of(s));
        }
        for (Stage s : group) {
            when(stageRepository.findByLoanTypeAndCode(LoanType.GROUP, s.getCode())).thenReturn(Optional.of(s));
        }

        AtomicLong eventIds = new AtomicLong(1);
        when(stageEventRepository.maxSeq(any(), any())).thenReturn(Optional.of(1));
        when(stageEventRepository.saveAndFlush(any())).thenAnswer(inv -> {
            StageEvent ev = inv.getArgument(0);
            ev.setId(eventIds.getAndIncrement());
            return ev;
        });

        businessPort = new InMemoryStageSubjectPort(LoanType.BUSINESS, "sn_business", "loan_application");
        groupPort = new InMemoryStageSubjectPort(LoanType.GROUP, "sn_group", "member_loan_application");
        stageEngine = new StageEngine(
            new StageList(stageRepository),
            stageEventRepository,
            userRepository,
            publisher,
            clock,
            List.of(businessPort, groupPort));
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    @Test // U4
    void sendBackEnforcesBarrierStages() {
        authenticate(LoanType.BUSINESS, Set.of(
            PipelinePermissions.PIPELINE_DISBURSEMENT_ACT,
            PipelinePermissions.PIPELINE_FEE_ACT));

        businessPort.seed(10L, "DISBURSEMENT", StageStatus.PENDING, ApplicationStatus.APPROVED, 1L, 7L);
        StageView toShop = stageEngine.sendBack(
            new StageRef(LoanType.BUSINESS, 10L), "DISBURSEMENT", "SHOP_VERIFICATION", "Need fresh shop photo");
        assertThat(toShop.currentStage()).isEqualTo("SHOP_VERIFICATION");
        assertThat(toShop.stageStatus()).isEqualTo(StageStatus.SENT_BACK);
        assertThat(toShop.status()).isEqualTo(ApplicationStatus.IN_PROGRESS);

        businessPort.seed(11L, "DISBURSEMENT", StageStatus.PENDING, ApplicationStatus.APPROVED, 1L, 7L);
        StageView toFee = stageEngine.sendBack(
            new StageRef(LoanType.BUSINESS, 11L), "DISBURSEMENT", "FEE", "Recheck fee receipt");
        assertThat(toFee.currentStage()).isEqualTo("FEE");

        businessPort.seed(12L, "DISBURSEMENT", StageStatus.PENDING, ApplicationStatus.APPROVED, 1L, 7L);
        assertThatThrownBy(() -> stageEngine.sendBack(
            new StageRef(LoanType.BUSINESS, 12L), "DISBURSEMENT", "TELE_VERIFICATION", "Past barrier"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("SEND_BACK_PAST_BARRIER");

        businessPort.seed(13L, "FEE", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 1L, 7L);
        StageView feeToDocs = stageEngine.sendBack(
            new StageRef(LoanType.BUSINESS, 13L), "FEE", "DOCUMENTS", "Fee not yet paid");
        assertThat(feeToDocs.currentStage()).isEqualTo("DOCUMENTS");
    }

    @Test // U5
    void completeSetsApprovedBeforeDisbursementAndDisbursedAtEnd() {
        authenticate(LoanType.BUSINESS, Set.of(
            PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT,
            PipelinePermissions.PIPELINE_DISBURSEMENT_ACT));

        businessPort.seed(20L, "SHOP_VERIFICATION", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 1L, 7L);
        StageView approved = stageEngine.complete(new StageRef(LoanType.BUSINESS, 20L), "SHOP_VERIFICATION", "Verified");
        assertThat(approved.currentStage()).isEqualTo("DISBURSEMENT");
        assertThat(approved.stageStatus()).isEqualTo(StageStatus.PENDING);
        assertThat(approved.status()).isEqualTo(ApplicationStatus.APPROVED);

        StageView disbursed = stageEngine.complete(new StageRef(LoanType.BUSINESS, 20L), "DISBURSEMENT", "Paid");
        assertThat(disbursed.currentStage()).isEqualTo("DISBURSEMENT");
        assertThat(disbursed.stageStatus()).isEqualTo(StageStatus.DONE);
        assertThat(disbursed.status()).isEqualTo(ApplicationStatus.DISBURSED);

        authenticate(LoanType.GROUP, Set.of(PipelinePermissions.PIPELINE_FEE_ACT));
        groupPort.seed(21L, "FEE", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 1L, 7L);
        StageView groupApproved = stageEngine.complete(new StageRef(LoanType.GROUP, 21L), "FEE", null);
        assertThat(groupApproved.currentStage()).isEqualTo("DISBURSEMENT");
        assertThat(groupApproved.status()).isEqualTo(ApplicationStatus.APPROVED);
    }

    @Test // U6
    void pipelinePermissionConstantsMatchStageCodeConvention() {
        for (Stage s : StageListTest.businessStages(true)) {
            assertThat(s.getPermissionCode()).isEqualTo("pipeline." + s.getCode().toLowerCase() + ".act");
        }
        assertThat(PipelinePermissions.PIPELINE_APPLY_ACT).isEqualTo("pipeline.apply.act");
        assertThat(PipelinePermissions.PIPELINE_DOCUMENTS_ACT).isEqualTo("pipeline.documents.act");
        assertThat(PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT).isEqualTo("pipeline.tele_verification.act");
        assertThat(PipelinePermissions.PIPELINE_FEE_ACT).isEqualTo("pipeline.fee.act");
        assertThat(PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT).isEqualTo("pipeline.shop_verification.act");
        assertThat(PipelinePermissions.PIPELINE_DISBURSEMENT_ACT).isEqualTo("pipeline.disbursement.act");
    }

    private static void authenticate(LoanType loanType, Set<String> actions) {
        CurrentUser principal = new CurrentUser(7L, "tester", "Test User", loanType, Set.of(1L), actions);
        SecurityContextHolder.getContext()
            .setAuthentication(new UsernamePasswordAuthenticationToken(principal, "n/a", List.of()));
    }
}

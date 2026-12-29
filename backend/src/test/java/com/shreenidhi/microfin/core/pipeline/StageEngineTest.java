package com.shreenidhi.microfin.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.pipeline.api.StageView;
import com.shreenidhi.microfin.core.pipeline.domain.Stage;
import com.shreenidhi.microfin.core.pipeline.domain.StageEvent;
import com.shreenidhi.microfin.core.pipeline.domain.StageEventRepository;
import com.shreenidhi.microfin.core.pipeline.domain.StageRepository;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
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
    void everySeededStageMapsToAPipelineActPermission() throws Exception {
        // Reads the real stage seed (T-07, V2) and the T-47 migration from the classpath, not a test fixture.
        String v2 = readMigration("V2__");
        Matcher rows = Pattern.compile("\\('(BUSINESS|GROUP)','([A-Z_]+)','[^']*',(\\d+),").matcher(
            v2.substring(v2.indexOf("INSERT INTO sn_core.stage ")));
        Map<String, RoleLoanType> actCodes = new HashMap<>();
        for (Field f : PipelinePermissions.class.getDeclaredFields()) {
            PermissionDef def = f.getAnnotation(PermissionDef.class);
            if (def != null && ((String) f.get(null)).endsWith(".act")) {
                actCodes.put((String) f.get(null), def.loanType());
            }
        }
        int seeded = 0;
        while (rows.find()) {
            seeded++;
            String code = "pipeline." + rows.group(2).toLowerCase(Locale.ROOT) + ".act";
            assertThat(actCodes).as("permission for seeded stage %s/%s", rows.group(1), rows.group(2))
                .containsKey(code);
            RoleLoanType lt = actCodes.get(code);
            assertThat(lt == RoleLoanType.BOTH || lt.name().equals(rows.group(1)))
                .as("loan type of %s covers %s", code, rows.group(1)).isTrue();
        }
        assertThat(seeded).isEqualTo(11);
        assertThat(actCodes).hasSize(6);

        String t47 = readMigration("__T-47_");
        assertThat(t47).contains("SET permission_code = CONCAT('pipeline.', LOWER(code), '.act')");
        actCodes.keySet().forEach(c -> assertThat(t47).contains("'" + c + "'"));
    }

    @Test // T-52 U5
    void genericCommandsRefusedWhenPortDisallowsStageAfter403And409() {
        StageSubjectPort restrictedPort = new InMemoryStageSubjectPort(
            LoanType.BUSINESS, "sn_business", "loan_application") {
            @Override
            public boolean allowsGenericCommands(String stageCode) {
                return !"DOCUMENTS".equals(stageCode);
            }
        };
        InMemoryStageSubjectPort restrictedInMemory = (InMemoryStageSubjectPort) restrictedPort;
        restrictedInMemory.seed(30L, "DOCUMENTS", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 1L, 7L);

        StageEngine restrictedEngine = new StageEngine(
            new StageList(stageRepository),
            stageEventRepository,
            mock(UserRepository.class),
            mock(ApplicationEventPublisher.class),
            Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), AppTime.IST),
            List.of(restrictedPort));

        // 403 before 400
        authenticate(LoanType.BUSINESS, Set.of(PipelinePermissions.PIPELINE_APPLY_ACT));
        assertThatThrownBy(() -> restrictedEngine.reject(
            new StageRef(LoanType.BUSINESS, 30L), "DOCUMENTS", "No perm", CommandOrigin.GENERIC_ENDPOINT))
            .isInstanceOf(ForbiddenException.class);

        // 409 before 400
        authenticate(LoanType.BUSINESS, Set.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT));
        assertThatThrownBy(() -> restrictedEngine.reject(
            new StageRef(LoanType.BUSINESS, 30L), "FEE", "Stale stage", CommandOrigin.GENERIC_ENDPOINT))
            .isInstanceOf(ConflictException.class);

        // GENERIC_ENDPOINT -> 400 USE_STAGE_ENDPOINT
        assertThatThrownBy(() -> restrictedEngine.reject(
            new StageRef(LoanType.BUSINESS, 30L), "DOCUMENTS", "Use stage endpoint", CommandOrigin.GENERIC_ENDPOINT))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("USE_STAGE_ENDPOINT");

        // STAGE_SERVICE -> ok
        StageView rejected = restrictedEngine.reject(
            new StageRef(LoanType.BUSINESS, 30L), "DOCUMENTS", "Stage service", CommandOrigin.STAGE_SERVICE);
        assertThat(rejected.status()).isEqualTo(ApplicationStatus.REJECTED);
    }

    private static String readMigration(String nameFragment) throws Exception {
        Resource[] found = new PathMatchingResourcePatternResolver()
            .getResources("classpath:db/migration/*" + nameFragment + "*.sql");
        assertThat(found).as("migration matching %s", nameFragment).hasSize(1);
        try (var in = found[0].getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void authenticate(LoanType loanType, Set<String> actions) {
        CurrentUser principal = new CurrentUser(7L, "tester", "Test User", loanType, Set.of(1L), actions);
        SecurityContextHolder.getContext()
            .setAuthentication(new UsernamePasswordAuthenticationToken(principal, "n/a", List.of()));
    }
}

package com.shreenidhi.microfin.group.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserBranch;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.centres.domain.Centre;
import com.shreenidhi.microfin.group.centres.domain.CentreAgent;
import com.shreenidhi.microfin.group.centres.domain.CentreAgentRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreMember;
import com.shreenidhi.microfin.group.centres.domain.CentreMemberRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.group.members.domain.MemberStatus;
import com.shreenidhi.microfin.group.members.domain.Nominee;
import com.shreenidhi.microfin.group.members.domain.NomineeRepository;
import com.shreenidhi.microfin.ledger.schedule.LoanPermissions;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests I1–I10 for T-44 group processing fee and meeting-day disbursement.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, GroupFeeDisbursementIntegrationTest.FixedClockConfig.class})
class GroupFeeDisbursementIntegrationTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedT44Clock() {
            // 2026-12-23 is a Wednesday in IST
            return Clock.fixed(Instant.parse("2026-12-23T06:00:00Z"), AppTime.IST);
        }
    }

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 23);
    private static final AtomicLong APP_SEQ = new AtomicLong(1);

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate appJdbc;
    @Autowired private MySQLContainer mysqlContainer;
    @Autowired private StateRepository stateRepository;
    @Autowired private RegionRepository regionRepository;
    @Autowired private BranchRepository branchRepository;
    @Autowired private UserLoginRepository userLoginRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private UserBranchRepository userBranchRepository;
    @Autowired private CentreRepository centreRepository;
    @Autowired private CentreAgentRepository centreAgentRepository;
    @Autowired private CentreMemberRepository centreMemberRepository;
    @Autowired private MemberRepository memberRepository;
    @Autowired private NomineeRepository nomineeRepository;
    @Autowired private GroupApplicationRepository applicationRepository;

    private Branch branch1;
    private Branch branch2;
    private User staff1;
    private User agent1;
    private User otherStaff;
    private Long glStdId;
    private String origAllowedFrequencies;
    private Integer origBackdateLimit;
    private BigDecimal origFeeGstPercent;
    private Centre wedCentre;
    private CentreAgent activeAgentRow;
    private Member member;

    @BeforeEach
    void setUp() {
        cleanAll();
        JobActor.set(SystemUser.ID);

        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state.setActive(true);
        state = stateRepository.saveAndFlush(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region.setActive(true);
        region = regionRepository.saveAndFlush(region);

        branch1 = createBranch(region.getId(), "G01", "Group Branch 1");
        branch2 = createBranch(region.getId(), "G02", "Group Branch 2");

        staff1 = createUser("9500000001", "T44STF1", "Group Staff", List.of(branch1.getId()));
        agent1 = createUser("9500000002", "T44AGT1", "Centre Agent", List.of(branch1.getId()));
        otherStaff = createUser("9500000003", "T44OTH1", "Other Staff", List.of(branch1.getId()));

        Map<String, Object> glRow = appJdbc.queryForMap(
            "SELECT id, allowed_frequencies, backdate_limit_days, fee_gst_percent FROM sn_core.loan_product WHERE code = 'GL-STD'");
        glStdId = ((Number) glRow.get("id")).longValue();
        origAllowedFrequencies = (String) glRow.get("allowed_frequencies");
        origBackdateLimit = glRow.get("backdate_limit_days") == null ? 0 : ((Number) glRow.get("backdate_limit_days")).intValue();
        origFeeGstPercent = glRow.get("fee_gst_percent") == null ? null : new BigDecimal(glRow.get("fee_gst_percent").toString());

        appJdbc.update(
            "UPDATE sn_core.loan_product SET allowed_frequencies = 'DAILY,WEEKLY,FORTNIGHTLY,MONTHLY', "
                + "backdate_limit_days = 3, fee_gst_percent = 18.00 WHERE id = ?",
            glStdId);

        wedCentre = new Centre();
        wedCentre.setCentreNumber("G01/26-27/00001");
        wedCentre.setName("Wednesday Centre");
        wedCentre.setBranchId(branch1.getId());
        wedCentre.setMeetingDay(MeetingDay.WED);
        wedCentre.setMinMembers(1);
        wedCentre.setMaxMembers(10);
        wedCentre.setStatus(CentreStatus.ACTIVE);
        wedCentre = centreRepository.saveAndFlush(wedCentre);

        CentreAgent ca = new CentreAgent();
        ca.setCentreId(wedCentre.getId());
        ca.setAgentUserId(agent1.getId());
        ca.setStartDate(LocalDate.of(2026, 12, 1));
        activeAgentRow = centreAgentRepository.saveAndFlush(ca);

        member = new Member();
        member.setMemberNumber("G01/26-27/M00001");
        member.setAadhaarNumber("922345678901");
        member.setFirstName("Lakshmi");
        member.setLastName("Devi");
        member.setDateOfBirth(LocalDate.of(1991, 6, 10));
        member.setPhone("9876543211");
        member.setBranchId(branch1.getId());
        member.setStatus(MemberStatus.ACTIVE);
        member = memberRepository.saveAndFlush(member);

        Nominee nominee = new Nominee();
        nominee.setMemberId(member.getId());
        nominee.setName("Raju");
        nominee.setRelation("SPOUSE");
        nomineeRepository.saveAndFlush(nominee);

        CentreMember cm = new CentreMember();
        cm.setCentreId(wedCentre.getId());
        cm.setMemberId(member.getId());
        cm.setJoinedOn(LocalDate.of(2026, 12, 1));
        centreMemberRepository.saveAndFlush(cm);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        if (glStdId != null) {
            appJdbc.update(
                "UPDATE sn_core.loan_product SET allowed_frequencies = ?, backdate_limit_days = ?, fee_gst_percent = ? WHERE id = ?",
                origAllowedFrequencies, origBackdateLimit, origFeeGstPercent, glStdId);
        }
        cleanAll();
    }

    @Test // I1-I4
    void unauthorizedAndOutOfBranchUsersReceive403AcrossAllFourEndpoints() throws Exception {
        GroupApplication app = createApplication("FEE", StageStatus.PENDING, RepaymentFrequency.WEEKLY);
        Authentication noPerms = auth(staff1, Set.of(), DataScope.ALL, Set.of(branch1.getId()));

        mockMvc.perform(get("/api/group/applications/{id}/fee", app.getId()).with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/applications/{id}/disbursement", app.getId()).with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/applications/{id}/fee", app.getId())
                .with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"action\":\"PAY\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"disbursedAmount\":25000.00,\"disbursedOn\":\"2026-12-23\",\"mode\":\"CASH\"}"))
            .andExpect(status().isForbidden());

        Authentication otherBranch = auth(staff1, Set.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW,
            PipelinePermissions.PIPELINE_FEE_ACT,
            PipelinePermissions.PIPELINE_DISBURSEMENT_ACT
        ), DataScope.BRANCH, Set.of(branch2.getId()));

        mockMvc.perform(get("/api/group/applications/{id}/fee", app.getId()).with(authentication(otherBranch)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/applications/{id}/disbursement", app.getId()).with(authentication(otherBranch)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/applications/{id}/fee", app.getId())
                .with(authentication(otherBranch))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"action\":\"PAY\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(otherBranch))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"disbursedAmount\":25000.00,\"disbursedOn\":\"2026-12-23\",\"mode\":\"CASH\"}"))
            .andExpect(status().isForbidden());

        Authentication feeOnly = auth(staff1, Set.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW,
            PipelinePermissions.PIPELINE_FEE_ACT
        ), DataScope.BRANCH, Set.of(branch1.getId()));

        mockMvc.perform(post("/api/group/applications/{id}/fee", app.getId())
                .with(authentication(feeOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"action\":\"WAIVE\",\"remarks\":\"No waive permission\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/applications/{id}/fee", app.getId())
                .with(authentication(feeOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"action\":\"PAY\",\"otherFeeAmount\":50.00,\"amountPaid\":345.00,\"paidOn\":\"2026-12-23\",\"paymentMode\":\"CASH\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(feeOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"disbursedAmount\":25000.00,\"disbursedOn\":\"2026-12-23\",\"mode\":\"CASH\"}"))
            .andExpect(status().isForbidden());
    }

    @Test // I5
    void feePayWithGstAndOtherFeeAndWaiveAdvanceStageToDisbursement() throws Exception {
        Authentication actor = fullBranchAuth(staff1);
        GroupApplication payApp = createApplication("FEE", StageStatus.PENDING, RepaymentFrequency.WEEKLY);

        mockMvc.perform(get("/api/group/applications/{id}/fee", payApp.getId()).with(authentication(actor)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.sanctionedAmount").value(25000.0))
            .andExpect(jsonPath("$.gstPercent").value(18.0));

        // 25000 * 2.00% = 500.00, 18% GST on 500 = 90.00, otherFeeAmount = 150.00 => totalDue = 740.00
        mockMvc.perform(post("/api/group/applications/{id}/fee", payApp.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "version": %d,
                      "action": "PAY",
                      "feePercent": 2.0000,
                      "otherFeeAmount": 150.00,
                      "amountPaid": 700.00,
                      "paidOn": "2026-12-23",
                      "paymentMode": "CASH"
                    }
                    """.formatted(payApp.getVersion())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("FEE_AMOUNT_MISMATCH"));

        mockMvc.perform(post("/api/group/applications/{id}/fee", payApp.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "version": %d,
                      "action": "PAY",
                      "feePercent": 2.0000,
                      "otherFeeAmount": 150.00,
                      "amountPaid": 740.00,
                      "paidOn": "2026-12-23",
                      "paymentMode": "CASH",
                      "remarks": "Collected fee + extra charges"
                    }
                    """.formatted(payApp.getVersion())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PAID"))
            .andExpect(jsonPath("$.feeAmount").value(500.0))
            .andExpect(jsonPath("$.gstAmount").value(90.0))
            .andExpect(jsonPath("$.otherFeeAmount").value(150.0))
            .andExpect(jsonPath("$.totalDue").value(740.0));

        GroupApplication afterPay = applicationRepository.findById(payApp.getId()).orElseThrow();
        assertThat(afterPay.getCurrentStage()).isEqualTo("DISBURSEMENT");
        assertThat(afterPay.getStageStatus()).isEqualTo(StageStatus.PENDING);

        Map<String, Object> feeRow = appJdbc.queryForMap(
            "SELECT id, status, fee_amount, gst_amount, other_fee_amount, amount_paid, charge_id, receipt_id "
                + "FROM sn_group.processing_fee WHERE application_id = ?",
            payApp.getId());
        assertThat(feeRow.get("status")).isEqualTo("PAID");
        assertThat(new BigDecimal(feeRow.get("fee_amount").toString())).isEqualByComparingTo("500.00");
        assertThat(new BigDecimal(feeRow.get("gst_amount").toString())).isEqualByComparingTo("90.00");
        assertThat(new BigDecimal(feeRow.get("other_fee_amount").toString())).isEqualByComparingTo("150.00");
        assertThat(new BigDecimal(feeRow.get("amount_paid").toString())).isEqualByComparingTo("740.00");
        assertThat(feeRow.get("charge_id")).isNull();
        assertThat(feeRow.get("receipt_id")).isNull();

        Map<String, Object> feeAudit = appJdbc.queryForMap(
            "SELECT user_id, action, CAST(after_json AS CHAR) AS after_text FROM sn_core.audit_log "
                + "WHERE schema_name = 'sn_group' AND table_name = 'processing_fee' AND row_id = ? ORDER BY id DESC LIMIT 1",
            feeRow.get("id"));
        assertThat(((Number) feeAudit.get("user_id")).longValue()).isEqualTo(staff1.getId());
        assertThat(feeAudit.get("action")).isEqualTo("INSERT");
        assertThat(feeAudit.get("after_text").toString()).contains("PAID");

        // Rule 4: re-settling an already PAID fee even if stage is reset back to FEE -> 409 FEE_ALREADY_SETTLED
        appJdbc.update(
            "UPDATE sn_group.member_loan_application SET status = 'IN_PROGRESS', current_stage = 'FEE', stage_status = 'PENDING' WHERE id = ?",
            payApp.getId());
        GroupApplication resetFeeApp = applicationRepository.findById(payApp.getId()).orElseThrow();
        mockMvc.perform(post("/api/group/applications/{id}/fee", payApp.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"action":"PAY","amountPaid":740.00,"paidOn":"2026-12-23","paymentMode":"CASH"}
                    """.formatted(resetFeeApp.getVersion())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("FEE_ALREADY_SETTLED"));

        GroupApplication waiveApp = createApplicationForMember(
            createMember("G01/26-27/M00002", "922345678902", "9876543212"),
            "FEE", StageStatus.PENDING, RepaymentFrequency.WEEKLY, 6);
        mockMvc.perform(post("/api/group/applications/{id}/fee", waiveApp.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "version": %d,
                      "action": "WAIVE",
                      "remarks": "Approved hardship waiver"
                    }
                    """.formatted(waiveApp.getVersion())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("WAIVED"));

        GroupApplication afterWaive = applicationRepository.findById(waiveApp.getId()).orElseThrow();
        assertThat(afterWaive.getCurrentStage()).isEqualTo("DISBURSEMENT");
        assertThat(afterWaive.getStageStatus()).isEqualTo(StageStatus.PENDING);

        Map<String, Object> waiveRow = appJdbc.queryForMap(
            "SELECT id, status, amount_paid, other_fee_amount, paid_on, payment_mode, collected_by "
                + "FROM sn_group.processing_fee WHERE application_id = ?",
            waiveApp.getId());
        assertThat(waiveRow.get("status")).isEqualTo("WAIVED");
        assertThat(new BigDecimal(waiveRow.get("amount_paid").toString())).isEqualByComparingTo("0.00");
        assertThat(new BigDecimal(waiveRow.get("other_fee_amount").toString())).isEqualByComparingTo("0.00");
        assertThat(waiveRow.get("paid_on")).isNull();
        assertThat(waiveRow.get("payment_mode")).isNull();
        assertThat(((Number) waiveRow.get("collected_by")).longValue()).isEqualTo(staff1.getId());

        Map<String, Object> waiveAudit = appJdbc.queryForMap(
            "SELECT user_id, action FROM sn_core.audit_log "
                + "WHERE schema_name = 'sn_group' AND table_name = 'processing_fee' AND row_id = ? ORDER BY id DESC LIMIT 1",
            waiveRow.get("id"));
        assertThat(((Number) waiveAudit.get("user_id")).longValue()).isEqualTo(staff1.getId());
        assertThat(waiveAudit.get("action")).isEqualTo("INSERT");
    }

    @Test // I6
    void weeklyDisbursementOnWednesdayCentreWithPaidFeePostsBalancedJournalsAndSchedule() throws Exception {
        Authentication actor = fullBranchAuth(staff1);
        GroupApplication app = createApplication("FEE", StageStatus.PENDING, RepaymentFrequency.WEEKLY);

        // Pay fee with 2.00% + 100.00 otherFee + 18% GST on 500.00 (= 90.00) -> 690.00
        mockMvc.perform(post("/api/group/applications/{id}/fee", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "version": %d,
                      "action": "PAY",
                      "feePercent": 2.0000,
                      "otherFeeAmount": 100.00,
                      "amountPaid": 690.00,
                      "paidOn": "2026-12-23",
                      "paymentMode": "CASH"
                    }
                    """.formatted(app.getVersion())))
            .andExpect(status().isOk());

        GroupApplication atDisb = applicationRepository.findById(app.getId()).orElseThrow();
        // 2026-12-23 is Wednesday -> next Wednesday strictly after is 2026-12-30
        mockMvc.perform(get("/api/group/applications/{id}/disbursement", app.getId()).with(authentication(actor)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.centreMeetingDay").value("WED"))
            .andExpect(jsonPath("$.centreAgentUserId").value(agent1.getId()))
            .andExpect(jsonPath("$.repaymentFrequency").value("WEEKLY"))
            .andExpect(jsonPath("$.defaultFirstDueDate").value("2026-12-30"))
            .andExpect(jsonPath("$.disbursed").value(false));

        String disbJson = mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "version": %d,
                      "disbursedAmount": 25000.00,
                      "disbursedOn": "2026-12-23",
                      "mode": "BANK_TRANSFER",
                      "reference": "NEFT-1001",
                      "remarks": "Meeting day release"
                    }
                    """.formatted(atDisb.getVersion())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loanId").isNumber())
            .andExpect(jsonPath("$.loanNumber").isNotEmpty())
            .andExpect(jsonPath("$.firstDueDate").value("2026-12-30"))
            .andExpect(jsonPath("$.centreAgentUserId").value(agent1.getId()))
            .andExpect(jsonPath("$.currentStage").value("DISBURSEMENT"))
            .andExpect(jsonPath("$.stageStatus").value("DONE"))
            .andExpect(jsonPath("$.status").value("DISBURSED"))
            .andReturn().getResponse().getContentAsString();

        long loanId = objectMapper.readTree(disbJson).get("loanId").asLong();

        Map<String, Object> loanRow = appJdbc.queryForMap(
            "SELECT status, start_date, end_date, instalment_count, principal FROM sn_group.loan_account WHERE id = ?",
            loanId);
        assertThat(loanRow.get("status")).isEqualTo("ACTIVE");
        assertThat(LocalDate.parse(loanRow.get("start_date").toString())).isEqualTo(TODAY.plusDays(1));
        assertThat(new BigDecimal(loanRow.get("principal").toString())).isEqualByComparingTo("25000.00");

        LocalDate endDate = LocalDate.parse(loanRow.get("end_date").toString());
        List<LocalDate> dueDates = appJdbc.queryForList(
            "SELECT due_date FROM sn_group.loan_installment WHERE loan_id = ? ORDER BY seq_no",
            LocalDate.class, loanId);
        assertThat(dueDates).isNotEmpty();
        assertThat(((Number) loanRow.get("instalment_count")).intValue()).isEqualTo(dueDates.size());
        assertThat(dueDates.getFirst()).isEqualTo(LocalDate.of(2026, 12, 30));
        assertThat(dueDates).allSatisfy(d -> {
            assertThat(d.getDayOfWeek()).isEqualTo(DayOfWeek.WEDNESDAY);
            assertThat(!d.isBefore(TODAY) && !d.isAfter(endDate)).isTrue();
        });

        List<String> journalTypes = appJdbc.queryForList(
            "SELECT entry_type FROM sn_group.journal_entry WHERE loan_id = ? ORDER BY id",
            String.class, loanId);
        assertThat(journalTypes).containsExactly("DISBURSEMENT", "CHARGE", "RECEIPT");

        List<Map<String, Object>> balanceRows = appJdbc.queryForList(
            "SELECT jl.entry_id, "
                + "SUM(CASE WHEN jl.direction = 'DEBIT' THEN jl.amount ELSE 0 END) AS dr, "
                + "SUM(CASE WHEN jl.direction = 'CREDIT' THEN jl.amount ELSE 0 END) AS cr "
                + "FROM sn_group.journal_line jl "
                + "JOIN sn_group.journal_entry je ON je.id = jl.entry_id "
                + "WHERE je.loan_id = ? GROUP BY jl.entry_id",
            loanId);
        assertThat(balanceRows).hasSize(3);
        assertThat(balanceRows).allSatisfy(r -> assertThat(new BigDecimal(r.get("dr").toString()))
            .isEqualByComparingTo(new BigDecimal(r.get("cr").toString())));

        Map<String, Object> feeLinks = appJdbc.queryForMap(
            "SELECT charge_id, receipt_id FROM sn_group.processing_fee WHERE application_id = ?",
            app.getId());
        assertThat(feeLinks.get("charge_id")).isNotNull();
        assertThat(feeLinks.get("receipt_id")).isNotNull();

        BigDecimal chargeAmt = appJdbc.queryForObject(
            "SELECT amount FROM sn_group.loan_charge WHERE id = ?",
            BigDecimal.class, feeLinks.get("charge_id"));
        BigDecimal receiptAmt = appJdbc.queryForObject(
            "SELECT amount FROM sn_group.loan_receipt WHERE id = ?",
            BigDecimal.class, feeLinks.get("receipt_id"));
        assertThat(chargeAmt).isEqualByComparingTo("690.00");
        assertThat(receiptAmt).isEqualByComparingTo("690.00");

        Long disbId = appJdbc.queryForObject(
            "SELECT id FROM sn_group.disbursement WHERE application_id = ? AND loan_id = ?",
            Long.class, app.getId(), loanId);
        assertThat(disbId).isNotNull();

        Map<String, Object> disbAudit = appJdbc.queryForMap(
            "SELECT user_id, action FROM sn_core.audit_log "
                + "WHERE schema_name = 'sn_group' AND table_name = 'disbursement' AND row_id = ? ORDER BY id DESC LIMIT 1",
            disbId);
        assertThat(((Number) disbAudit.get("user_id")).longValue()).isEqualTo(staff1.getId());
        assertThat(disbAudit.get("action")).isEqualTo("INSERT");
    }

    @Test // I7
    void monthlyAndFortnightlyDisbursementsWithWaivedFeeSkipChargesAndFollowSchedule() throws Exception {
        Authentication actor = fullBranchAuth(staff1);

        GroupApplication monthlyApp = waiveAndMoveToDisbursement(member.getId(), RepaymentFrequency.MONTHLY, 3, actor);
        String monthlyJson = mockMvc.perform(post("/api/group/applications/{id}/disbursement", monthlyApp.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(monthlyApp.getVersion())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.firstDueDate").value("2026-12-30"))
            .andReturn().getResponse().getContentAsString();
        long monthlyLoanId = objectMapper.readTree(monthlyJson).get("loanId").asLong();

        List<LocalDate> monthlyDates = appJdbc.queryForList(
            "SELECT due_date FROM sn_group.loan_installment WHERE loan_id = ? ORDER BY seq_no",
            LocalDate.class, monthlyLoanId);
        assertThat(monthlyDates).containsExactly(
            LocalDate.of(2026, 12, 30),
            LocalDate.of(2027, 1, 30),
            LocalDate.of(2027, 2, 28)
        );
        assertThat(appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.loan_charge WHERE loan_id = ?", Integer.class, monthlyLoanId)).isZero();
        assertThat(appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.loan_receipt WHERE loan_id = ?", Integer.class, monthlyLoanId)).isZero();

        Long member2Id = createMember("G01/26-27/M00003", "922345678903", "9876543213");
        GroupApplication fortApp = waiveAndMoveToDisbursement(member2Id, RepaymentFrequency.FORTNIGHTLY, 3, actor);
        String fortJson = mockMvc.perform(post("/api/group/applications/{id}/disbursement", fortApp.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(fortApp.getVersion())))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        long fortLoanId = objectMapper.readTree(fortJson).get("loanId").asLong();

        List<LocalDate> fortDates = appJdbc.queryForList(
            "SELECT due_date FROM sn_group.loan_installment WHERE loan_id = ? ORDER BY seq_no",
            LocalDate.class, fortLoanId);
        assertThat(fortDates).hasSizeGreaterThan(1);
        for (int i = 1; i < fortDates.size(); i++) {
            assertThat(ChronoUnit.DAYS.between(fortDates.get(i - 1), fortDates.get(i))).isEqualTo(14);
        }
        assertThat(appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.loan_charge WHERE loan_id = ?", Integer.class, fortLoanId)).isZero();
        assertThat(appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.loan_receipt WHERE loan_id = ?", Integer.class, fortLoanId)).isZero();

        // DAILY centre + DAILY loan happy path (firstDueDate = null)
        Centre dailyCentre = new Centre();
        dailyCentre.setCentreNumber("G01/26-27/00002");
        dailyCentre.setName("Daily Centre");
        dailyCentre.setBranchId(branch1.getId());
        dailyCentre.setMeetingDay(MeetingDay.DAILY);
        dailyCentre.setMinMembers(1);
        dailyCentre.setMaxMembers(10);
        dailyCentre.setStatus(CentreStatus.ACTIVE);
        dailyCentre = centreRepository.saveAndFlush(dailyCentre);

        CentreAgent dailyAgent = new CentreAgent();
        dailyAgent.setCentreId(dailyCentre.getId());
        dailyAgent.setAgentUserId(agent1.getId());
        dailyAgent.setStartDate(LocalDate.of(2026, 12, 1));
        centreAgentRepository.saveAndFlush(dailyAgent);

        Member dailyMember = new Member();
        dailyMember.setMemberNumber("G01/26-27/M00009");
        dailyMember.setAadhaarNumber("922345678909");
        dailyMember.setFirstName("Daily");
        dailyMember.setLastName("Member");
        dailyMember.setDateOfBirth(LocalDate.of(1992, 5, 10));
        dailyMember.setPhone("9876543219");
        dailyMember.setBranchId(branch1.getId());
        dailyMember.setStatus(MemberStatus.ACTIVE);
        dailyMember = memberRepository.saveAndFlush(dailyMember);

        Nominee dailyNom = new Nominee();
        dailyNom.setMemberId(dailyMember.getId());
        dailyNom.setName("Nominee");
        dailyNom.setRelation("SPOUSE");
        nomineeRepository.saveAndFlush(dailyNom);

        CentreMember dailyCm = new CentreMember();
        dailyCm.setCentreId(dailyCentre.getId());
        dailyCm.setMemberId(dailyMember.getId());
        dailyCm.setJoinedOn(LocalDate.of(2026, 12, 1));
        centreMemberRepository.saveAndFlush(dailyCm);

        GroupApplication dailyApp = new GroupApplication();
        dailyApp.setApplicationNumber("G01/26-27/TD1");
        dailyApp.setMemberId(dailyMember.getId());
        dailyApp.setCentreId(dailyCentre.getId());
        dailyApp.setBranchId(branch1.getId());
        dailyApp.setProductId(glStdId);
        dailyApp.setRequestedAmount(new BigDecimal("25000.00"));
        dailyApp.setSanctionedAmount(new BigDecimal("25000.00"));
        dailyApp.setInterestRate(new BigDecimal("1.5000"));
        dailyApp.setRateBasis(RateBasis.MONTHLY);
        dailyApp.setInterestMethod(InterestMethod.FLAT);
        dailyApp.setRepaymentFrequency(RepaymentFrequency.DAILY);
        dailyApp.setTenureMonths(1);
        dailyApp.setLoanPurpose("Vendor");
        dailyApp.setCurrentStage("FEE");
        dailyApp.setStageStatus(StageStatus.PENDING);
        dailyApp.setStatus(ApplicationStatus.IN_PROGRESS);
        dailyApp.setAppliedOn(TODAY);
        dailyApp = applicationRepository.saveAndFlush(dailyApp);

        mockMvc.perform(post("/api/group/applications/{id}/fee", dailyApp.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"action":"WAIVE","remarks":"Waived for daily test"}
                    """.formatted(dailyApp.getVersion())))
            .andExpect(status().isOk());
        dailyApp = applicationRepository.findById(dailyApp.getId()).orElseThrow();

        mockMvc.perform(get("/api/group/applications/{id}/disbursement", dailyApp.getId())
                .with(authentication(actor)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.defaultFirstDueDate").isEmpty());

        mockMvc.perform(post("/api/group/applications/{id}/disbursement", dailyApp.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(dailyApp.getVersion())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.firstDueDate").value("2026-12-24"))
            .andExpect(jsonPath("$.status").value("DISBURSED"));
    }

    @Test // I8
    void disbursementGuardsEnforceFeeVersionMemberCentreAgentAndDoubleDisburse() throws Exception {
        Authentication actor = fullBranchAuth(staff1);

        // Unsettled fee row -> 400 PROCESSING_FEE_NOT_SETTLED
        Long guardMemberId = createMember("G01/26-27/M00004", "922345678904", "9876543214");
        GroupApplication noFeeApp = createApplicationForMember(
            guardMemberId, "DISBURSEMENT", StageStatus.PENDING, RepaymentFrequency.WEEKLY, 6);
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", noFeeApp.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(noFeeApp.getVersion())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PROCESSING_FEE_NOT_SETTLED"));

        GroupApplication mismatchApp = waiveAndMoveToDisbursement(
            createMember("G01/26-27/M00005", "922345678905", "9876543215"),
            RepaymentFrequency.DAILY, 3, actor);
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", mismatchApp.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(mismatchApp.getVersion())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("MEETING_DAY_FREQUENCY_MISMATCH"));

        GroupApplication app = waiveAndMoveToDisbursement(member.getId(), RepaymentFrequency.WEEKLY, 6, actor);

        // Stale version -> 409 STALE_VERSION
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(app.getVersion() + 99)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("STALE_VERSION"));

        // Inactive centre -> 409 CENTRE_NOT_ACTIVE
        appJdbc.update("UPDATE sn_group.centre SET status = 'INACTIVE' WHERE id = ?", wedCentre.getId());
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(app.getVersion())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CENTRE_NOT_ACTIVE"));
        appJdbc.update("UPDATE sn_group.centre SET status = 'ACTIVE' WHERE id = ?", wedCentre.getId());

        // Inactive member -> 409 MEMBER_NOT_ACTIVE
        member.setStatus(MemberStatus.INACTIVE);
        member.setStatusReason("Left village");
        member = memberRepository.saveAndFlush(member);
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(app.getVersion())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("MEMBER_NOT_ACTIVE"));
        member.setStatus(MemberStatus.ACTIVE);
        member.setStatusReason(null);
        member = memberRepository.saveAndFlush(member);

        // Below min members -> 409 CENTRE_BELOW_MIN_MEMBERS (wedCentre has 3 members: member, guardMember, M00005)
        appJdbc.update("UPDATE sn_group.centre SET min_members = 10 WHERE id = ?", wedCentre.getId());
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(app.getVersion())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CENTRE_BELOW_MIN_MEMBERS"));
        appJdbc.update("UPDATE sn_group.centre SET min_members = 1 WHERE id = ?", wedCentre.getId());

        // No active centre agent -> 409 CENTRE_NO_ACTIVE_AGENT
        appJdbc.update("UPDATE sn_group.centre_agent SET end_date = ? WHERE id = ?", TODAY, activeAgentRow.getId());
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(app.getVersion())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CENTRE_NO_ACTIVE_AGENT"));
        appJdbc.update("UPDATE sn_group.centre_agent SET end_date = NULL WHERE id = ?", activeAgentRow.getId());

        // Valid disbursement succeeds
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(app.getVersion())))
            .andExpect(status().isOk());

        // Double disburse guard -> 409 ALREADY_DISBURSED
        appJdbc.update(
            "UPDATE sn_group.member_loan_application SET status = 'APPROVED', stage_status = 'PENDING' WHERE id = ?",
            app.getId());
        GroupApplication resetApp = applicationRepository.findById(app.getId()).orElseThrow();
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(resetApp.getVersion())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ALREADY_DISBURSED"));
    }

    @Test // I9-I10
    void ownScopeCentreAgentSucceedsNonHolderBlockedAndGenericRejectBlocked() throws Exception {
        GroupApplication app = createApplication("FEE", StageStatus.PENDING, RepaymentFrequency.WEEKLY);

        Authentication nonHolderOwn = auth(otherStaff, Set.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW,
            PipelinePermissions.PIPELINE_FEE_ACT,
            PipelinePermissions.PIPELINE_FEE_WAIVE,
            PipelinePermissions.PIPELINE_DISBURSEMENT_ACT
        ), DataScope.OWN, Set.of(branch1.getId()));

        Authentication holderOwn = auth(agent1, Set.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW,
            PipelinePermissions.PIPELINE_FEE_ACT,
            PipelinePermissions.PIPELINE_FEE_WAIVE,
            PipelinePermissions.PIPELINE_DISBURSEMENT_ACT
        ), DataScope.OWN, Set.of(branch1.getId()));

        Authentication adminAll = fullBranchAuth(staff1);

        // Non-holder in OWN scope -> 403 at FEE and generic reject blocked (I10 at FEE)
        mockMvc.perform(post("/api/group/applications/{id}/fee", app.getId())
                .with(authentication(nonHolderOwn))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"action":"WAIVE","remarks":"Should fail"}
                    """.formatted(app.getVersion())))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/pipeline/applications/{id}/reject", app.getId())
                .with(authentication(adminAll))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedStage\":\"FEE\",\"reason\":\"Admin reject blocked\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("USE_STAGE_ENDPOINT"));

        // Centre holder in OWN scope waives FEE -> 200
        mockMvc.perform(post("/api/group/applications/{id}/fee", app.getId())
                .with(authentication(holderOwn))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"action":"WAIVE","remarks":"Centre agent waives fee"}
                    """.formatted(app.getVersion())))
            .andExpect(status().isOk());

        GroupApplication atDisb = applicationRepository.findById(app.getId()).orElseThrow();

        // Non-holder in OWN scope -> 403 at DISBURSEMENT; generic reject blocked (I10 at DISBURSEMENT)
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(nonHolderOwn))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(atDisb.getVersion())))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/pipeline/applications/{id}/reject", app.getId())
                .with(authentication(adminAll))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedStage\":\"DISBURSEMENT\",\"reason\":\"Admin reject blocked\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("USE_STAGE_ENDPOINT"));

        // Centre holder in OWN scope disburses -> 200
        mockMvc.perform(post("/api/group/applications/{id}/disbursement", app.getId())
                .with(authentication(holderOwn))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":25000.00,"disbursedOn":"2026-12-23","mode":"CASH"}
                    """.formatted(atDisb.getVersion())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DISBURSED"));
    }

    private GroupApplication waiveAndMoveToDisbursement(
        Long memberId, RepaymentFrequency frequency, int tenureMonths, Authentication actor
    ) throws Exception {
        GroupApplication app = createApplicationForMember(memberId, "FEE", StageStatus.PENDING, frequency, tenureMonths);
        mockMvc.perform(post("/api/group/applications/{id}/fee", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"action":"WAIVE","remarks":"Waived for schedule test"}
                    """.formatted(app.getVersion())))
            .andExpect(status().isOk());
        return applicationRepository.findById(app.getId()).orElseThrow();
    }

    private Long createMember(String memberNumber, String aadhaar, String phone) {
        Member m = new Member();
        m.setMemberNumber(memberNumber);
        m.setAadhaarNumber(aadhaar);
        m.setFirstName("Member");
        m.setLastName("Test");
        m.setDateOfBirth(LocalDate.of(1992, 5, 10));
        m.setPhone(phone);
        m.setBranchId(branch1.getId());
        m.setStatus(MemberStatus.ACTIVE);
        m = memberRepository.saveAndFlush(m);

        Nominee nom = new Nominee();
        nom.setMemberId(m.getId());
        nom.setName("Nominee");
        nom.setRelation("SPOUSE");
        nomineeRepository.saveAndFlush(nom);

        CentreMember cm = new CentreMember();
        cm.setCentreId(wedCentre.getId());
        cm.setMemberId(m.getId());
        cm.setJoinedOn(LocalDate.of(2026, 12, 1));
        centreMemberRepository.saveAndFlush(cm);
        return m.getId();
    }

    private GroupApplication createApplication(String stage, StageStatus stageStatus, RepaymentFrequency frequency) {
        return createApplicationForMember(member.getId(), stage, stageStatus, frequency, 6);
    }

    private GroupApplication createApplicationForMember(
        Long memberId, String stage, StageStatus stageStatus, RepaymentFrequency frequency, int tenureMonths
    ) {
        GroupApplication app = new GroupApplication();
        app.setApplicationNumber("G01/26-27/T" + APP_SEQ.getAndIncrement());
        app.setMemberId(memberId);
        app.setCentreId(wedCentre.getId());
        app.setBranchId(branch1.getId());
        app.setProductId(glStdId);
        app.setRequestedAmount(new BigDecimal("25000.00"));
        app.setSanctionedAmount(new BigDecimal("25000.00"));
        app.setInterestRate(new BigDecimal("1.5000"));
        app.setRateBasis(RateBasis.MONTHLY);
        app.setInterestMethod(InterestMethod.FLAT);
        app.setRepaymentFrequency(frequency);
        app.setTenureMonths(tenureMonths);
        app.setLoanPurpose("Small Trade");
        app.setCurrentStage(stage);
        app.setStageStatus(stageStatus);
        app.setStatus(ApplicationStatus.IN_PROGRESS);
        app.setAppliedOn(TODAY);
        return applicationRepository.saveAndFlush(app);
    }

    private Branch createBranch(Long regionId, String code, String name) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(RoleLoanType.GROUP);
        b.setActive(true);
        return branchRepository.saveAndFlush(b);
    }

    private User createUser(String phone, String code, String name, List<Long> branchIds) {
        UserLogin login = new UserLogin();
        login.setUsername(code.toLowerCase(java.util.Locale.ROOT));
        login.setPhone(phone);
        login.setPasswordHash("x");
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setEmployeeCode(code);
        user.setFirstName(name);
        user.setLastName("User");
        user.setActive(true);
        user = userRepository.saveAndFlush(user);

        for (int i = 0; i < branchIds.size(); i++) {
            UserBranch ub = new UserBranch();
            ub.setUserId(user.getId());
            ub.setBranchId(branchIds.get(i));
            ub.setPrimaryBranch(i == 0);
            userBranchRepository.saveAndFlush(ub);
        }
        return user;
    }

    private Authentication fullBranchAuth(User user) {
        return auth(user, Set.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW,
            PipelinePermissions.PIPELINE_FEE_ACT,
            PipelinePermissions.PIPELINE_FEE_WAIVE,
            PipelinePermissions.PIPELINE_DISBURSEMENT_ACT,
            LoanPermissions.LOAN_OVERRIDE_TERMS
        ), DataScope.BRANCH, Set.of(branch1.getId()));
    }

    private static Authentication auth(User user, Set<String> actions, DataScope scope, Set<Long> branches) {
        Map<String, DataScope> scopes = actions.stream().collect(Collectors.toMap(a -> a, a -> scope));
        AccessClaims claims = new AccessClaims(user.getId(), LoanType.GROUP, branches, scopes);
        return AccessAuthentications.from(claims, "user" + user.getId(), "User " + user.getId());
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_group.disbursement");
        jdbc.update("DELETE FROM sn_group.processing_fee");
        jdbc.update("DELETE FROM sn_group.journal_line");
        jdbc.update("DELETE FROM sn_group.journal_entry");
        jdbc.update("DELETE FROM sn_group.loan_allocation");
        jdbc.update("DELETE FROM sn_group.loan_receipt");
        jdbc.update("DELETE FROM sn_group.loan_charge");
        jdbc.update("DELETE FROM sn_group.loan_installment");
        jdbc.update("DELETE FROM sn_group.loan_status_history");
        jdbc.update("DELETE FROM sn_group.loan_account");
        jdbc.update("DELETE FROM sn_core.stage_event");
        jdbc.update("DELETE FROM sn_group.tele_verification");
        jdbc.update("DELETE FROM sn_group.loan_document");
        jdbc.update("DELETE FROM sn_group.member_loan_application");
        jdbc.update("DELETE FROM sn_group.centre_size_request");
        jdbc.update("DELETE FROM sn_group.centre_member");
        jdbc.update("DELETE FROM sn_group.centre_agent");
        jdbc.update("DELETE FROM sn_group.member_file");
        jdbc.update("DELETE FROM sn_group.nominee");
        jdbc.update("DELETE FROM sn_group.centre");
        jdbc.update("DELETE FROM sn_group.member");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }
}

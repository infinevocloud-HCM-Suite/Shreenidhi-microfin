package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.customers.CustomerPermissions;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import com.shreenidhi.microfin.business.customers.domain.Gender;
import com.shreenidhi.microfin.business.customers.domain.MaritalStatus;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests for T-34 application file upload, stage gate, link, and remove (spec §11 I12–I14). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ApplicationFileIntegrationTest {

    private static final byte[] PDF_BYTES = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF"
        .getBytes(StandardCharsets.US_ASCII);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate appJdbc;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired LoanProductRepository loanProductRepository;

    private State state;
    private Branch branch;
    private User staff;
    private Long blStdId;

    @BeforeEach
    void setUp() {
        cleanAll();
        JobActor.set(SystemUser.ID);

        state = new State();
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

        branch = new Branch();
        branch.setRegionId(region.getId());
        branch.setCode("B01");
        branch.setName("Branch One");
        branch.setLoanType(RoleLoanType.BUSINESS);
        branch.setActive(true);
        branch = branchRepository.saveAndFlush(branch);

        UserLogin ul = new UserLogin();
        ul.setUsername("file.staff");
        ul.setPasswordHash("!");
        ul.setActive(true);
        ul = userLoginRepository.saveAndFlush(ul);
        staff = new User();
        staff.setLoginId(ul.getId());
        staff.setFirstName("File");
        staff.setLastName("Staff");
        staff.setActive(true);
        staff = userRepository.saveAndFlush(staff);

        blStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I12, I13, I14
    void fileUploadStageGateLimitLinkAndRemove() throws Exception {
        Customer cust1 = createCustomer("999988887779", "9876543210");
        Customer cust2 = createCustomer("222233334444", "9876543211");

        Authentication applyAndView = auth(staff.getId(), Set.of(branch.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_DOCUMENTS_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH
        ));

        MvcResult created = mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAndView))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": %d,
                      "branchId": %d,
                      "productId": %d,
                      "requestedAmount": 50000,
                      "tenureMonths": 12,
                      "termsAccepted": true,
                      "guarantors": [
                        {"name": "G1", "phone": "9876543219", "aadhaarNumber": "999988887780", "relation": "SPOUSE"}
                      ]
                    }
                    """.formatted(cust1.getId(), branch.getId(), blStdId)))
            .andExpect(status().isCreated())
            .andReturn();

        JsonNode appJson = objectMapper.readTree(created.getResponse().getContentAsString());
        long appId = appJson.get("id").asLong();
        long g1Id = appJson.get("guarantors").get(0).get("id").asLong();

        // I12: APPLICANT PHOTO -> customer_file (not application_file)
        MockMultipartFile pdf = new MockMultipartFile("file", "doc.pdf", "application/pdf", PDF_BYTES);
        MvcResult custFileRes = mockMvc.perform(multipart("/api/business/applications/{id}/files", appId)
                .file(pdf)
                .param("appliesTo", "APPLICANT")
                .param("fileType", "PHOTO")
                .with(authentication(applyAndView)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.source").value("CUSTOMER_FILE"))
            .andReturn();
        long custFileId = objectMapper.readTree(custFileRes.getResponse().getContentAsString()).get("id").asLong();

        Integer custFiles = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.customer_file WHERE id = ? AND customer_id = ?",
            Integer.class, custFileId, cust1.getId());
        assertThat(custFiles).isEqualTo(1);

        // I12: GUARANTOR AADHAAR for active guarantor -> 201; inactive/missing guarantor -> 400; CHEQUE as GUARANTOR -> 400
        MvcResult gFileRes = mockMvc.perform(multipart("/api/business/applications/{id}/files", appId)
                .file(pdf)
                .param("appliesTo", "GUARANTOR")
                .param("fileType", "AADHAAR")
                .param("guarantorId", String.valueOf(g1Id))
                .with(authentication(applyAndView)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.source").value("APPLICATION_FILE"))
            .andReturn();
        long gFileId = objectMapper.readTree(gFileRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(multipart("/api/business/applications/{id}/files", appId)
                .file(pdf)
                .param("appliesTo", "GUARANTOR")
                .param("fileType", "AADHAAR")
                .param("guarantorId", "999999")
                .with(authentication(applyAndView)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("FILE_TYPE_NOT_ALLOWED_HERE"));

        mockMvc.perform(multipart("/api/business/applications/{id}/files", appId)
                .file(pdf)
                .param("appliesTo", "GUARANTOR")
                .param("fileType", "CHEQUE")
                .param("guarantorId", String.valueOf(g1Id))
                .with(authentication(applyAndView)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("FILE_TYPE_NOT_ALLOWED_HERE"));

        // I14: GET /files/{id}/link for APPLICATION_FILE and CUSTOMER_FILE without customer.view, plus 404 for other customer
        Authentication viewOnlyApp = auth(staff.getId(), Set.of(branch.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH
        ));
        mockMvc.perform(get("/api/business/applications/{id}/files/{fileId}/link", appId, gFileId)
                .param("source", "APPLICATION_FILE")
                .with(authentication(viewOnlyApp)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.url").isNotEmpty());
        Integer appFileViews = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'application_file' AND row_id = ? AND action = 'FILE_VIEW'",
            Integer.class, gFileId);
        assertThat(appFileViews).isEqualTo(1);

        mockMvc.perform(get("/api/business/applications/{id}/files/{fileId}/link", appId, custFileId)
                .param("source", "CUSTOMER_FILE")
                .with(authentication(viewOnlyApp)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.url").isNotEmpty());
        Integer custFileViews = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'customer_file' AND row_id = ? AND action = 'FILE_VIEW'",
            Integer.class, custFileId);
        assertThat(custFileViews).isEqualTo(1);
        Integer applicantInAppFiles = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.application_file WHERE application_id = ? AND applies_to <> 'GUARANTOR'",
            Integer.class, appId);
        assertThat(applicantInAppFiles).isZero();

        // Customer 2's file -> 404
        Authentication custEdit = auth(staff.getId(), Set.of(branch.getId()), Map.of(
            CustomerPermissions.VIEW, DataScope.BRANCH,
            CustomerPermissions.EDIT, DataScope.BRANCH
        ));
        MvcResult otherFileRes = mockMvc.perform(multipart("/api/business/customers/{id}/files", cust2.getId())
                .file(pdf)
                .param("fileType", "PHOTO")
                .with(authentication(custEdit)))
            .andExpect(status().isCreated())
            .andReturn();
        long otherCustFileId = objectMapper.readTree(otherFileRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/business/applications/{id}/files/{fileId}/link", appId, otherCustFileId)
                .param("source", "CUSTOMER_FILE")
                .with(authentication(viewOnlyApp)))
            .andExpect(status().isNotFound());

        // I14: POST /remove with reason -> soft removed
        mockMvc.perform(post("/api/business/applications/{id}/files/{fileId}/remove", appId, gFileId)
                .with(authentication(applyAndView))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Blurry scan"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false))
            .andExpect(jsonPath("$.removeReason").value("Blurry scan"));
        Map<String, Object> removed = appJdbc.queryForMap(
            "SELECT active, removed_at, removed_by, remove_reason FROM sn_business.application_file WHERE id = ?", gFileId);
        assertThat(removed.get("active")).isEqualTo(Boolean.FALSE);
        assertThat(removed.get("removed_at")).isNotNull();
        assertThat(((Number) removed.get("removed_by")).longValue()).isEqualTo(staff.getId());
        assertThat(removed.get("remove_reason")).isEqualTo("Blurry scan");

        // I13: 30 active files + 31st -> 400 APPLICATION_FILE_LIMIT
        long lastShopFileId = 0;
        for (int i = 0; i < 30; i++) {
            MvcResult shopRes = mockMvc.perform(multipart("/api/business/applications/{id}/files", appId)
                    .file(pdf)
                    .param("appliesTo", "SHOP")
                    .param("fileType", "SHOP_FRONT")
                    .with(authentication(applyAndView)))
                .andExpect(status().isCreated())
                .andReturn();
            lastShopFileId = objectMapper.readTree(shopRes.getResponse().getContentAsString()).get("id").asLong();
        }
        mockMvc.perform(multipart("/api/business/applications/{id}/files", appId)
                .file(pdf)
                .param("appliesTo", "SHOP")
                .param("fileType", "SHOP_FRONT")
                .with(authentication(applyAndView)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("APPLICATION_FILE_LIMIT"));

        // I13: TELE_VERIFICATION -> STAGE_FILES_LOCKED; SHOP_VERIFICATION allows SHOP only; REJECTED -> APPLICATION_CLOSED
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("UPDATE sn_business.loan_application SET current_stage = 'TELE_VERIFICATION' WHERE id = ?", appId);
        mockMvc.perform(multipart("/api/business/applications/{id}/files", appId)
                .file(pdf)
                .param("appliesTo", "SHOP")
                .param("fileType", "SHOP_FRONT")
                .with(authentication(applyAndView)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("STAGE_FILES_LOCKED"));
        mockMvc.perform(post("/api/business/applications/{id}/files/{fileId}/remove", appId, lastShopFileId)
                .with(authentication(applyAndView))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Wrong photo"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("STAGE_FILES_LOCKED"));

        migrateJdbc.update("UPDATE sn_business.loan_application SET current_stage = 'SHOP_VERIFICATION' WHERE id = ?", appId);
        mockMvc.perform(multipart("/api/business/applications/{id}/files", appId)
                .file(pdf)
                .param("appliesTo", "APPLICANT")
                .param("fileType", "PHOTO")
                .with(authentication(applyAndView)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("STAGE_FILES_LOCKED"));

        // SHOP at SHOP_VERIFICATION with pipeline.shop_verification.act only: remove one (at the 30 limit), then upload -> 201
        Authentication shopOnly = auth(staff.getId(), Set.of(branch.getId()), Map.of(
            PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT, DataScope.BRANCH
        ));
        mockMvc.perform(post("/api/business/applications/{id}/files/{fileId}/remove", appId, lastShopFileId)
                .with(authentication(shopOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Retake inside"}
                    """))
            .andExpect(status().isOk());
        mockMvc.perform(multipart("/api/business/applications/{id}/files", appId)
                .file(pdf)
                .param("appliesTo", "SHOP")
                .param("fileType", "SHOP_INSIDE")
                .with(authentication(shopOnly)))
            .andExpect(status().isCreated());

        migrateJdbc.update("UPDATE sn_business.loan_application SET status = 'REJECTED', stage_status = 'FAILED' WHERE id = ?", appId);
        mockMvc.perform(multipart("/api/business/applications/{id}/files", appId)
                .file(pdf)
                .param("appliesTo", "SHOP")
                .param("fileType", "SHOP_FRONT")
                .with(authentication(applyAndView)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("APPLICATION_CLOSED"));
    }

    private Customer createCustomer(String aadhaar, String phone) {
        Customer c = new Customer();
        c.setCustomerNumber("B01/26-27/C" + System.nanoTime() % 100000);
        c.setBranchId(branch.getId());
        c.setName("Customer " + aadhaar.substring(8));
        c.setGender(Gender.MALE);
        c.setMaritalStatus(MaritalStatus.MARRIED);
        c.setDateOfBirth(LocalDate.of(1990, 1, 15));
        c.setPhone(phone);
        c.setAadhaarNumber(aadhaar);
        c.setAddress("Test Address");
        c.setDistrict("Bengaluru");
        c.setStateId(state.getId());
        c.setPincode("560001");
        c.setStatus(CustomerStatus.ACTIVE);
        return customerRepository.saveAndFlush(c);
    }

    private static Authentication auth(Long userId, Set<Long> branchIds, Map<String, DataScope> scopes) {
        CurrentUser cu = new CurrentUser(
            userId, "user" + userId, "User " + userId, LoanType.BUSINESS, branchIds, scopes);
        List<SimpleGrantedAuthority> authorities = scopes.keySet().stream()
            .map(SimpleGrantedAuthority::new)
            .toList();
        return new UsernamePasswordAuthenticationToken(cu, null, authorities);
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_business.loan_account");
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor");
        jdbc.update("DELETE FROM sn_business.guarantor_lock");
        jdbc.update("DELETE FROM sn_business.loan_application");
        jdbc.update("DELETE FROM sn_business.customer_file");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_core.stage_event");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.users WHERE id <> ?", SystemUser.ID);
        jdbc.update("DELETE FROM sn_core.user_login WHERE id <> ?", SystemUser.ID);
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }
}

package com.shreenidhi.microfin.business.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerFileRepository;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.files.FileStoreProperties;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I15, I16 for T-33 customer KYC files. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class CustomerFileIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired CustomerFileRepository customerFileRepository;
    @Autowired FileStoreProperties fileStoreProperties;
    @Autowired AuditLogRepository auditLogRepository;

    private Customer customer;
    private Branch branch;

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

        branch = new Branch();
        branch.setRegionId(region.getId());
        branch.setCode("B01");
        branch.setName("Branch One");
        branch.setLoanType(RoleLoanType.BUSINESS);
        branch.setActive(true);
        branch = branchRepository.saveAndFlush(branch);

        Customer c = new Customer();
        c.setCustomerNumber("B01/26-27/00001");
        c.setName("File Customer");
        c.setAadhaarNumber("234567890124");
        c.setPhone("9876543210");
        c.setPanNumber("ABCDE1234F");
        c.setDateOfBirth(LocalDate.of(1990, 1, 1));
        c.setStateId(state.getId());
        c.setBranchId(branch.getId());
        c.setPincode("560001");
        customer = customerRepository.saveAndFlush(c);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I15
    void uploadListSignedLinkAndSoftRemoveCustomerFile() throws Exception {
        Authentication editorAuth = auth(Map.of(
            CustomerPermissions.VIEW, DataScope.ALL,
            CustomerPermissions.EDIT, DataScope.ALL,
            "account.file.view", DataScope.ALL
        ));

        byte[] jpegBytes = createTinyJpeg();
        MockMultipartFile file = new MockMultipartFile("file", "photo.jpg", "image/jpeg", jpegBytes);

        MvcResult uploadRes = mockMvc.perform(multipart("/api/business/customers/" + customer.getId() + "/files")
                .file(file)
                .param("fileType", "PHOTO")
                .with(authentication(editorAuth)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.fileType").value("PHOTO"))
            .andExpect(jsonPath("$.active").value(true))
            .andReturn();
        Long fileId = objectMapper.readTree(uploadRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/business/customers/" + customer.getId() + "/files")
                .with(authentication(editorAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(fileId));

        MvcResult linkRes = mockMvc.perform(get("/api/business/customers/" + customer.getId() + "/files/" + fileId + "/link")
                .with(authentication(editorAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.url").isNotEmpty())
            .andReturn();
        String url = objectMapper.readTree(linkRes.getResponse().getContentAsString()).get("url").asString();

        mockMvc.perform(get(java.net.URI.create(url)).with(authentication(editorAuth)))
            .andExpect(status().isOk());

        List<AuditLog> fileViewAudits = auditLogRepository.findAll().stream()
            .filter(a -> "customer_file".equals(a.getTableName()) && a.getAction() == AuditAction.FILE_VIEW)
            .toList();
        assertThat(fileViewAudits).hasSize(1);

        List<AuditLog> insertAudits = auditLogRepository.findAll().stream()
            .filter(a -> "customer_file".equals(a.getTableName())
                && a.getRowId().equals(fileId)
                && a.getAction() == AuditAction.INSERT)
            .toList();
        assertThat(insertAudits).hasSize(1);

        // Soft remove
        mockMvc.perform(post("/api/business/customers/" + customer.getId() + "/files/" + fileId + "/remove")
                .with(authentication(editorAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Blurry image replaced\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        List<AuditLog> removeAudits = auditLogRepository.findAll().stream()
            .filter(a -> "customer_file".equals(a.getTableName())
                && a.getRowId().equals(fileId)
                && a.getAction() == AuditAction.UPDATE)
            .toList();
        assertThat(removeAudits).hasSize(1);
        assertThat(removeAudits.getFirst().getReason()).isEqualTo("Blurry image replaced");

        // Default list excludes removed
        mockMvc.perform(get("/api/business/customers/" + customer.getId() + "/files")
                .with(authentication(editorAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));

        // includeRemoved=true includes it
        mockMvc.perform(get("/api/business/customers/" + customer.getId() + "/files")
                .param("includeRemoved", "true")
                .with(authentication(editorAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1));
    }

    @Test // I16
    void rejectsPdfOver10Mb() throws Exception {
        Authentication editorAuth = auth(Map.of(
            CustomerPermissions.VIEW, DataScope.ALL,
            CustomerPermissions.EDIT, DataScope.ALL
        ));

        byte[] oversizedPdf = new byte[10 * 1024 * 1024 + 1024];
        System.arraycopy("%PDF-1.4\n".getBytes(), 0, oversizedPdf, 0, 9);
        MockMultipartFile file = new MockMultipartFile(
            "file", "large.pdf", "application/pdf", oversizedPdf);

        java.nio.file.Path customerDocDir = fileStoreProperties.getDir()
            .resolve("customer_document");
        long filesBefore = java.nio.file.Files.exists(customerDocDir)
            ? java.nio.file.Files.walk(customerDocDir).filter(java.nio.file.Files::isRegularFile).count()
            : 0L;

        mockMvc.perform(multipart("/api/business/customers/" + customer.getId() + "/files")
                .file(file)
                .param("fileType", "BANK_STATEMENT")
                .with(authentication(editorAuth)))
            .andExpect(status().isPayloadTooLarge())
            .andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));

        assertThat(customerFileRepository.count()).isZero();
        long filesAfter = java.nio.file.Files.exists(customerDocDir)
            ? java.nio.file.Files.walk(customerDocDir).filter(java.nio.file.Files::isRegularFile).count()
            : 0L;
        assertThat(filesAfter).isEqualTo(filesBefore);
    }

    private static byte[] createTinyJpeg() throws Exception {
        BufferedImage img = new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        return out.toByteArray();
    }

    private Authentication auth(Map<String, DataScope> scopes) {
        return AccessAuthentications.from(
            new AccessClaims(1L, LoanType.BUSINESS, Set.of(branch.getId()), scopes),
            "admin",
            "Admin"
        );
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_business.agent_loan_assignment");
        jdbc.update("DELETE FROM sn_business.journal_line");
        jdbc.update("DELETE FROM sn_business.journal_entry");
        jdbc.update("DELETE FROM sn_business.loan_allocation");
        jdbc.update("DELETE FROM sn_business.loan_receipt");
        jdbc.update("DELETE FROM sn_business.cash_handover");
        jdbc.update("DELETE FROM sn_business.loan_charge");
        jdbc.update("DELETE FROM sn_business.loan_installment");
        jdbc.update("DELETE FROM sn_business.loan_status_history");
        jdbc.update("DELETE FROM sn_business.loan_account");
        jdbc.update("DELETE FROM sn_business.customer_file");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }
}

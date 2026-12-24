package com.shreenidhi.microfin.common.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.BlobServiceClient;
import com.azure.storage.blob.BlobServiceClientBuilder;
import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.customers.CustomerPermissions;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerFileRepository;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.ImplicitGrants;
import com.shreenidhi.microfin.common.security.token.SessionGuard;
import com.shreenidhi.microfin.common.security.token.TokenStage;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.files.FileLinks;
import com.shreenidhi.microfin.core.files.FileRef;
import com.shreenidhi.microfin.core.files.FileViewLink;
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
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.azure.AzuriteContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I1–I5 for {@link BlobFileStore} against Testcontainers Azurite and MySQL (T-29). */
@Testcontainers
@SpringBootTest(properties = {
    "app.files.store=blob",
    "app.files.blob.container=loan-docs"
})
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, BlobFileStoreIntegrationTest.AzuriteBlobConfig.class })
@ActiveProfiles("test")
class BlobFileStoreIntegrationTest {

    private static final byte[] SAMPLE_PDF = "%PDF-1.7\n1 0 obj\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);

    @Container
    static final AzuriteContainer AZURITE = new AzuriteContainer(
        DockerImageName.parse("mcr.microsoft.com/azure-storage/azurite:3.37.0"))
        .withEnv("AZURITE_SKIP_API_VERSION_CHECK", "true");

    @TestConfiguration(proxyBeanMethods = false)
    static class AzuriteBlobConfig {

        @Bean
        BlobContainerClient blobContainerClient(FileStoreProperties properties) {
            // Test credentials come exclusively from the Testcontainers module at run time.
            BlobServiceClient serviceClient = new BlobServiceClientBuilder()
                .connectionString(AZURITE.getConnectionString())
                .buildClient();
            BlobContainerClient containerClient = serviceClient.getBlobContainerClient(
                properties.getBlob().getContainer());
            containerClient.createIfNotExists();
            return containerClient;
        }
    }

    @Autowired ApplicationContext applicationContext;
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired BlobContainerClient blobContainerClient;
    @Autowired FileStore fileStore;
    @Autowired FileLinks fileLinks;
    @Autowired LinkSignature linkSignature;
    @Autowired Clock clock;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired AccessTokenCodec accessTokenCodec;
    @Autowired SessionGuard sessionGuard;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired CustomerFileRepository customerFileRepository;

    private final List<String> createdKeys = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        cleanAll();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        JobActor.clear();
        for (String key : createdKeys) {
            fileStore.delete(key);
        }
        createdKeys.clear();
        for (Long userId : createdUserIds) {
            sessionGuard.evict(userId);
        }
        createdUserIds.clear();
        cleanAll();
    }

    @Test // I1, I3
    void i1PutGetSizeExistsDeleteMatchesLocalBehaviorAndSelectsSingleBean() throws Exception {
        assertThat(applicationContext.getBeansOfType(FileStore.class)).hasSize(1);
        assertThat(fileStore).isInstanceOf(BlobFileStore.class);
        assertThat(applicationContext.getBeansOfType(LocalFileStore.class)).isEmpty();

        byte[] payload = "hello-blob-document".getBytes(StandardCharsets.UTF_8);
        String expectedSha = HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(payload));

        StoredFile stored = fileStore.put(
            FileCategory.CUSTOMER_DOCUMENT,
            "KycDoc.PDF",
            "application/pdf",
            new ByteArrayInputStream(payload),
            payload.length);
        createdKeys.add(stored.key());

        assertThat(stored.key()).matches("^customer_document/\\d{4}/\\d{2}/[0-9a-f-]{36}\\.pdf$");
        assertThat(stored.size()).isEqualTo(payload.length);
        assertThat(stored.contentType()).isEqualTo("application/pdf");
        assertThat(stored.sha256()).isEqualTo(expectedSha);
        assertThat(fileStore.exists(stored.key())).isTrue();
        assertThat(fileStore.size(stored.key())).contains((long) payload.length);

        try (InputStream in = fileStore.get(stored.key())) {
            assertThat(in.readAllBytes()).isEqualTo(payload);
        }

        assertThatThrownBy(() -> fileStore.get("../secret.txt"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fileStore.exists("customer_document/2026/12/not-a-uuid.pdf"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fileStore.delete("customer_document/2026/12/../abc.pdf"))
            .isInstanceOf(IllegalArgumentException.class);

        fileStore.delete(stored.key());
        createdKeys.remove(stored.key());
        assertThat(fileStore.exists(stored.key())).isFalse();
        assertThat(fileStore.size(stored.key())).isEmpty();
        assertThatThrownBy(() -> fileStore.get(stored.key())).isInstanceOf(NotFoundException.class);
    }

    @Test // I2
    void i2ViewLinkOpensForIssuingUserAndRefusesExpiredOrOtherUser() throws Exception {
        User owner = createStaff("blob.i2.owner");
        User other = createStaff("blob.i2.other");
        StoredFile stored = storeSamplePdf();

        FileViewLink link = issueLinkAs(owner, stored.key());
        assertThat(link.url()).startsWith("/api/files/view?").doesNotContain(AZURITE.getHost());

        MvcResult asyncResult = mockMvc.perform(get(URI.create(link.url()))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullTokenFor(owner)))
            .andExpect(request().asyncStarted())
            .andReturn();

        MvcResult served = mockMvc.perform(asyncDispatch(asyncResult))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/pdf"))
            .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, SAMPLE_PDF.length))
            .andReturn();
        assertThat(served.getResponse().getContentAsByteArray()).isEqualTo(SAMPLE_PDF);

        List<AuditLog> audits = auditLogRepository.findAll().stream()
            .filter(a -> a.getAction() == AuditAction.FILE_VIEW && "customer_file".equals(a.getTableName()))
            .toList();
        assertThat(audits).hasSize(1);
        assertThat(audits.getFirst().getUserId()).isEqualTo(owner.getId());

        long expiredExp = clock.instant().minus(Duration.ofMinutes(6)).getEpochSecond();
        URI expiredUri = UriComponentsBuilder.fromPath("/api/files/view")
            .queryParam("key", stored.key())
            .queryParam("exp", expiredExp)
            .queryParam("sig", linkSignature.sign(stored.key(), expiredExp, owner.getId()))
            .build()
            .encode()
            .toUri();
        mockMvc.perform(get(expiredUri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullTokenFor(owner)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FILE_LINK_EXPIRED"));

        mockMvc.perform(get(URI.create(link.url()))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullTokenFor(other)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FILE_LINK_INVALID"));
    }

    @Test // I4
    void i4MissingContainerInAzuriteFailsStartup() {
        BlobServiceClient serviceClient = new BlobServiceClientBuilder()
            .connectionString(AZURITE.getConnectionString())
            .buildClient();
        BlobContainerClient missingContainer = serviceClient.getBlobContainerClient(
            "missing-" + UUID.randomUUID());

        ObjectProvider<BlobContainerClient> containerProvider = new SingleBeanProvider<>(missingContainer);
        ObjectProvider<com.azure.core.credential.TokenCredential> tokenProvider = new SingleBeanProvider<>(null);

        assertThatThrownBy(() -> new BlobFileStore(
            new FileStoreProperties(), clock, linkSignature, containerProvider, tokenProvider))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("does not exist or is not reachable at start-up");
    }

    @Test // I5
    void i5CustomerUploadStoresInBlobAndReadsThroughSignedEndpointLink() throws Exception {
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

        Branch branch = new Branch();
        branch.setRegionId(region.getId());
        branch.setCode("B01");
        branch.setName("Branch One");
        branch.setLoanType(RoleLoanType.BUSINESS);
        branch.setActive(true);
        branch = branchRepository.saveAndFlush(branch);

        Customer customer = new Customer();
        customer.setCustomerNumber("B01/26-27/00009");
        customer.setName("Blob Customer");
        customer.setAadhaarNumber("234567890133");
        customer.setPhone("9876543219");
        customer.setPanNumber("ABCDE1235F");
        customer.setDateOfBirth(LocalDate.of(1992, 4, 12));
        customer.setStateId(state.getId());
        customer.setBranchId(branch.getId());
        customer.setPincode("560001");
        customer = customerRepository.saveAndFlush(customer);
        JobActor.clear();

        Authentication editorAuth = AccessAuthentications.from(
            new AccessClaims(1L, LoanType.BUSINESS, Set.of(branch.getId()), Map.of(
                CustomerPermissions.VIEW, DataScope.ALL,
                CustomerPermissions.EDIT, DataScope.ALL,
                "account.file.view", DataScope.ALL)),
            "admin",
            "Admin");

        BufferedImage img = new BufferedImage(12, 12, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream jpegOut = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", jpegOut);
        MockMultipartFile uploadFile = new MockMultipartFile("file", "photo.jpg", "image/jpeg", jpegOut.toByteArray());

        MvcResult uploadRes = mockMvc.perform(multipart("/api/business/customers/" + customer.getId() + "/files")
                .file(uploadFile)
                .param("fileType", "PHOTO")
                .with(authentication(editorAuth)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.fileType").value("PHOTO"))
            .andExpect(jsonPath("$.active").value(true))
            .andReturn();

        long fileId = objectMapper.readTree(uploadRes.getResponse().getContentAsString()).get("id").asLong();
        var savedRow = customerFileRepository.findById(fileId).orElseThrow();
        createdKeys.add(savedRow.getStorageKey());

        assertThat(blobContainerClient.getBlobClient(savedRow.getStorageKey()).exists()).isTrue();
        assertThat(fileStore.exists(savedRow.getStorageKey())).isTrue();

        MvcResult linkRes = mockMvc.perform(
                get("/api/business/customers/" + customer.getId() + "/files/" + fileId + "/link")
                    .with(authentication(editorAuth)))
            .andExpect(status().isOk())
            .andReturn();
        String url = objectMapper.readTree(linkRes.getResponse().getContentAsString()).get("url").asString();
        assertThat(url).startsWith("/api/files/view?").doesNotContain(AZURITE.getHost());

        MvcResult asyncView = mockMvc.perform(get(URI.create(url)).with(authentication(editorAuth)))
            .andExpect(request().asyncStarted())
            .andReturn();
        MvcResult downloaded = mockMvc.perform(asyncDispatch(asyncView))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
            .andReturn();
        byte[] servedBytes = downloaded.getResponse().getContentAsByteArray();
        assertThat(servedBytes).hasSize(savedRow.getSizeBytes().intValue());
        assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(servedBytes)))
            .isEqualTo(savedRow.getSha256());
    }

    private StoredFile storeSamplePdf() {
        StoredFile stored = fileStore.put(
            FileCategory.CUSTOMER_DOCUMENT,
            "pan-card.pdf",
            "application/pdf",
            new ByteArrayInputStream(SAMPLE_PDF),
            SAMPLE_PDF.length);
        createdKeys.add(stored.key());
        return stored;
    }

    private String fullTokenFor(User staff) {
        return accessTokenCodec.encode(
            TokenStage.FULL,
            staff.getId(),
            staff.getLoginId().toString(),
            "Files User",
            new AccessClaims(staff.getId(), LoanType.BUSINESS, Set.of(1L), ImplicitGrants.forStage(TokenStage.FULL)),
            null).token();
    }

    private FileViewLink issueLinkAs(User staff, String key) {
        // Use a fresh SecurityContext so we never mutate a SecurityContextImpl aliased by TestSecurityContextHolder.
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
            AccessAuthentications.from(
                new AccessClaims(staff.getId(), LoanType.BUSINESS, Set.of(1L), ImplicitGrants.forStage(TokenStage.FULL)),
                "blob.u",
                "Files User"));
        SecurityContextHolder.setContext(context);
        try {
            return fileLinks.issue(new FileRef(
                "sn_business", "customer_file", 42L, key, "pan-card.pdf", "application/pdf"));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private User createStaff(String username) {
        JobActor.set(SystemUser.ID);
        UserLogin ul = new UserLogin();
        ul.setUsername(username);
        ul.setEmail(username + "@shreenidhi.local");
        ul.setPhone("98764" + String.format("%05d", Math.floorMod(username.hashCode(), 100_000)));
        ul.setPasswordHash(passwordEncoder.encode("Tulip2026river"));
        ul.setMustResetPassword(false);
        ul.setActive(true);
        ul = userLoginRepository.save(ul);

        User u = new User();
        u.setLoginId(ul.getId());
        u.setFirstName("Blob");
        u.setLastName("User");
        u.setActive(true);
        u = userRepository.save(u);
        createdUserIds.add(u.getId());
        sessionGuard.evict(u.getId());
        return u;
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_business.document_check");
        jdbc.update("DELETE FROM sn_business.document_verification");
        jdbc.update("DELETE FROM sn_business.tele_verification");
        jdbc.update("DELETE FROM sn_business.processing_fee");
        jdbc.update("DELETE FROM sn_business.shop_verification");
        jdbc.update("DELETE FROM sn_business.disbursement");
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
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor");
        jdbc.update("DELETE FROM sn_business.guarantor_lock");
        jdbc.update("DELETE FROM sn_business.loan_application");
        jdbc.update("DELETE FROM sn_business.customer_file");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_core.stage_event");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.refresh_token");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role");
        jdbc.update("DELETE FROM sn_core.users WHERE id <> ?", SystemUser.ID);
        jdbc.update("DELETE FROM sn_core.user_login WHERE id <> ?", SystemUser.ID);
        jdbc.update("DELETE FROM sn_core.report_schedule");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    private static final class SingleBeanProvider<T> implements ObjectProvider<T> {

        private final T instance;

        private SingleBeanProvider(T instance) {
            this.instance = instance;
        }

        @Override
        public T getObject(Object... args) {
            if (instance == null) {
                throw new org.springframework.beans.factory.NoSuchBeanDefinitionException("none");
            }
            return instance;
        }

        @Override
        public T getIfAvailable() {
            return instance;
        }

        @Override
        public T getIfUnique() {
            return instance;
        }
    }
}

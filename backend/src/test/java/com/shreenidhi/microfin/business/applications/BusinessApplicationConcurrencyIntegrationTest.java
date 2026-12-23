package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.api.BusinessApplicationCreateRequest;
import com.shreenidhi.microfin.business.applications.api.BusinessApplicationDetail;
import com.shreenidhi.microfin.business.applications.api.BusinessApplicationUpdateRequest;
import com.shreenidhi.microfin.business.applications.api.GuarantorInput;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplicationRepository;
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
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Concurrency tests for T-34 customer lock and {@code guarantor_lock} serialisation (spec §11 I10). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class BusinessApplicationConcurrencyIntegrationTest {

    private static final String SHARED_G_AADHAAR = "999988887780";

    @Autowired MySQLContainer mysqlContainer;
    @Autowired BusinessApplicationService applicationService;
    @Autowired BusinessApplicationRepository applicationRepository;
    @Autowired StageEngine stageEngine;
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
        ul.setUsername("conc.staff");
        ul.setPasswordHash("!");
        ul.setActive(true);
        ul = userLoginRepository.saveAndFlush(ul);
        staff = new User();
        staff.setLoginId(ul.getId());
        staff.setFirstName("Conc");
        staff.setLastName("Staff");
        staff.setActive(true);
        staff = userRepository.saveAndFlush(staff);

        blStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        JobActor.clear();
        cleanAll();
    }

    @Test // I10(a) & I10(b)
    void parallelCreatesSerialiseOnCustomerAndGuarantorLock() throws Exception {
        Customer custA = createCustomer("999988887779", "9876543210");
        Customer custB = createCustomer("222233334444", "9876543211");
        Customer custC = createCustomer("333344445555", "9876543212");

        // I10(a): two parallel creates for same customer -> one succeeds, one fails with APPLICATION_IN_PROGRESS
        var reqSame = new BusinessApplicationCreateRequest(
            custA.getId(), branch.getId(), blStdId, new BigDecimal("50000"), 12, null, null, null,
            null, null, false, null, null, null, null, null, true,
            List.of(new GuarantorInput("Guarantor One", "9876543219", SHARED_G_AADHAAR, null, "SPOUSE", null, null, null)));

        List<String> sameResults = runConcurrently(
            () -> tryCreate(reqSame),
            () -> tryCreate(reqSame));
        assertThat(sameResults).containsExactlyInAnyOrder("OK", "APPLICATION_IN_PROGRESS");

        // Now SHARED_G_AADHAAR has 1 active guarantee (on custA's app).
        // I10(b): two parallel creates for custB and custC sharing SHARED_G_AADHAAR -> one OK, one GUARANTOR_LIMIT_REACHED
        var reqB = new BusinessApplicationCreateRequest(
            custB.getId(), branch.getId(), blStdId, new BigDecimal("50000"), 12, null, null, null,
            null, null, false, null, null, null, null, null, true,
            List.of(new GuarantorInput("Guarantor One", "9876543219", SHARED_G_AADHAAR, null, "SPOUSE", null, null, null)));
        var reqC = new BusinessApplicationCreateRequest(
            custC.getId(), branch.getId(), blStdId, new BigDecimal("50000"), 12, null, null, null,
            null, null, false, null, null, null, null, null, true,
            List.of(new GuarantorInput("Guarantor One", "9876543219", SHARED_G_AADHAAR, null, "SPOUSE", null, null, null)));

        List<String> sharedResults = runConcurrently(
            () -> tryCreate(reqB),
            () -> tryCreate(reqC));
        assertThat(sharedResults).containsExactlyInAnyOrder("OK", "GUARANTOR_LIMIT_REACHED");
    }

    @Test // review 2026-12-23: a create and a resubmit sharing a guarantor must not deadlock
    void parallelCreateAndResubmitSharingAGuarantorBothSucceed() throws Exception {
        List<String> guarantors = List.of("999988887780", "222233334444", "666677778888");
        for (int i = 0; i < guarantors.size(); i++) {
            String g = guarantors.get(i);
            Customer resubmitter = createCustomer("50000000" + (1000 + i * 2), "98765000" + (10 + i * 2));
            Customer applicant = createCustomer("50000000" + (1001 + i * 2), "98765000" + (11 + i * 2));
            GuarantorInput shared = new GuarantorInput("Shared G", "9876543219", g, null, "SPOUSE", null, null, null);

            // Application Y with guarantor g, sent back to APPLY
            setAuth();
            BusinessApplicationDetail y;
            try {
                y = applicationService.create(createRequest(resubmitter.getId(), shared));
                stageEngine.sendBack(new StageRef(LoanType.BUSINESS, y.id()), "DOCUMENTS", "APPLY", "Fix details");
            } finally {
                SecurityContextHolder.clearContext();
            }
            long version = applicationRepository.findById(y.id()).orElseThrow().getVersion();
            var update = new BusinessApplicationUpdateRequest(
                version, blStdId, new BigDecimal("50000"), 12, null, null, null, null, null, false, null, null, null,
                null, null, true, "Resubmitted", List.of(shared));

            List<String> results = runConcurrently(
                () -> tryCreate(createRequest(applicant.getId(), shared)),
                () -> tryUpdate(y.id(), update));
            assertThat(results).as("iteration %d", i).containsExactly("OK", "OK");
        }
    }

    private BusinessApplicationCreateRequest createRequest(Long customerId, GuarantorInput guarantor) {
        return new BusinessApplicationCreateRequest(
            customerId, branch.getId(), blStdId, new BigDecimal("50000"), 12, null, null, null,
            null, null, false, null, null, null, null, null, true, List.of(guarantor));
    }

    private String tryUpdate(Long id, BusinessApplicationUpdateRequest req) {
        try {
            setAuth();
            applicationService.update(id, req);
            return "OK";
        } catch (com.shreenidhi.microfin.common.error.ApiException ex) {
            return ex.getCode();
        } catch (RuntimeException ex) {
            return ex.getClass().getSimpleName();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private String tryCreate(BusinessApplicationCreateRequest req) {
        try {
            setAuth();
            applicationService.create(req);
            return "OK";
        } catch (com.shreenidhi.microfin.common.error.ApiException ex) {
            return ex.getCode();
        } catch (RuntimeException ex) {
            return ex.getClass().getSimpleName();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void setAuth() {
        Set<String> actions = Set.of(
            PipelinePermissions.PIPELINE_APPLY_ACT,
            PipelinePermissions.PIPELINE_DOCUMENTS_ACT,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW);
        Map<String, DataScope> scopes = Map.of(
            PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.ALL,
            PipelinePermissions.PIPELINE_DOCUMENTS_ACT, DataScope.ALL,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.ALL);
        CurrentUser cu = new CurrentUser(
            staff.getId(), "conc.staff", "Conc Staff", LoanType.BUSINESS, Set.of(branch.getId()), scopes);
        var auth = new UsernamePasswordAuthenticationToken(
            cu, null, actions.stream().map(SimpleGrantedAuthority::new).toList());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private static List<String> runConcurrently(Callable<String> task1, Callable<String> task2) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<String> f1 = pool.submit(() -> {
                ready.countDown();
                go.await();
                return task1.call();
            });
            Future<String> f2 = pool.submit(() -> {
                ready.countDown();
                go.await();
                return task2.call();
            });
            ready.await();
            go.countDown();
            return List.of(f1.get(), f2.get());
        } finally {
            pool.shutdownNow();
        }
    }

    private Customer createCustomer(String aadhaar, String phone) {
        Customer c = new Customer();
        c.setCustomerNumber("B01/26-27/C" + aadhaar.substring(6));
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

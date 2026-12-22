package com.shreenidhi.microfin.business.customers;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests (I11) for {@link CustomerBorrowerNamePort#matchingIds} query, phone_key, and 500-cap. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class CustomerBorrowerNamePortIntegrationTest {

    @Autowired MySQLContainer mysqlContainer;
    @Autowired CustomerBorrowerNamePort port;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;

    private Long branchId;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        cleanAll();
        JobActor.set(SystemUser.ID);

        State s = new State();
        s.setCode("KA");
        s.setName("Karnataka");
        s = stateRepository.saveAndFlush(s);

        Region r = new Region();
        r.setStateId(s.getId());
        r.setCode("BLR");
        r.setName("Bengaluru");
        r = regionRepository.saveAndFlush(r);

        Branch b = new Branch();
        b.setRegionId(r.getId());
        b.setCode("C01");
        b.setName("Cust Branch");
        b.setLoanType(RoleLoanType.BUSINESS);
        branchId = branchRepository.saveAndFlush(b).getId();
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I11
    void matchesPhoneKeyExcludesNeedsReviewByPhoneMatchesNameNumberAndCapsAt500Newest() {
        Long normalId = insertCustomer("C01/26-27/0010", "Ananya Rao", "9876500001", false, 1);
        Long reviewId = insertCustomer("C01/26-27/0011", "Rohan Review", "9876500002", true, 2);

        // Phone prefix matches only non-needs_review customer via phone_key
        assertThat(port.matchingIds(LoanType.BUSINESS, "98765")).containsExactly(normalId);

        // needs_review customer still matched by name (case-insensitive) and customer_number prefix
        assertThat(port.matchingIds(LoanType.BUSINESS, "rohan")).containsExactly(reviewId);
        assertThat(port.matchingIds(LoanType.BUSINESS, "C01/26-27/0011")).containsExactly(reviewId);

        // 501 matching customers -> returns 500 newest ids
        Long firstOf501 = insertCustomer("BULK-0001", "Bulk Matcher 001", "9100000001", false, 100);
        Long newestOf501 = firstOf501;
        for (int i = 2; i <= 501; i++) {
            newestOf501 = insertCustomer(
                String.format("BULK-%04d", i),
                "Bulk Matcher " + i,
                String.format("91000%05d", i),
                false,
                100 + i);
        }

        Set<Long> matched = port.matchingIds(LoanType.BUSINESS, "Bulk Matcher");
        assertThat(matched).hasSize(500);
        assertThat(matched).contains(newestOf501);
        assertThat(matched).doesNotContain(firstOf501);
    }

    private Long insertCustomer(String custNo, String name, String phone, boolean needsReview, int seq) {
        String aadhaar = String.format("3%011d", seq);
        String pan = String.format("T21AB%04dZ", seq % 10000);
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_business.customer "
                    + "(customer_number, aadhaar_number, pan_number, name, gender, date_of_birth, marital_status, "
                    + "phone, address, district, state_id, pincode, branch_id, status, needs_review, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, 'FEMALE', '1992-05-01', 'MARRIED', ?, 'Addr', 'BLR', 1, '560001', ?, 'ACTIVE', ?, ?, 1)",
                Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, custNo);
            ps.setString(2, aadhaar);
            ps.setString(3, pan);
            ps.setString(4, name);
            ps.setString(5, phone);
            ps.setLong(6, branchId);
            ps.setInt(7, needsReview ? 1 : 0);
            ps.setTimestamp(8, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private void cleanAll() {
        jdbc.update("DELETE FROM sn_business.agent_loan_assignment");
        for (String schema : List.of("sn_business", "sn_group")) {
            jdbc.update("DELETE FROM " + schema + ".foreclosure");
            jdbc.update("DELETE FROM " + schema + ".receipt_reversal_request");
            jdbc.update("DELETE FROM " + schema + ".journal_line");
            jdbc.update("DELETE FROM " + schema + ".journal_entry WHERE reversal_of_entry_id IS NOT NULL");
            jdbc.update("DELETE FROM " + schema + ".journal_entry");
            jdbc.update("DELETE FROM " + schema + ".loan_allocation");
            jdbc.update("DELETE FROM " + schema + ".loan_receipt WHERE reverses_receipt_id IS NOT NULL");
            jdbc.update("DELETE FROM " + schema + ".loan_receipt");
            jdbc.update("DELETE FROM " + schema + ".cash_handover");
            jdbc.update("DELETE FROM " + schema + ".loan_charge WHERE reverses_charge_id IS NOT NULL");
            jdbc.update("DELETE FROM " + schema + ".loan_charge");
            jdbc.update("DELETE FROM " + schema + ".loan_installment");
            jdbc.update("DELETE FROM " + schema + ".loan_status_history");
            jdbc.update("DELETE FROM " + schema + ".loan_account");
        }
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


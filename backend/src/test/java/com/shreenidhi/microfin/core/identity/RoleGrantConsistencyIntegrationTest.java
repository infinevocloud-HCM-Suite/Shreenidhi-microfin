package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Verifies every seeded {@code sn_core.role_permission} row obeys {@link RoleRules#fits} (T-05 I2).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RoleGrantConsistencyIntegrationTest {

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void everySeededRolePermissionFitsItsRoleLoanType() {
        List<String> mismatches = jdbcTemplate.query(
            """
            SELECT r.code, r.loan_type AS role_lt, p.code AS perm_code, p.loan_type AS perm_lt
            FROM sn_core.role_permission rp
            JOIN sn_core.roles r ON r.id = rp.role_id
            JOIN sn_core.permission p ON p.id = rp.permission_id
            """,
            (rs, rowNum) -> {
                RoleLoanType roleLt = RoleLoanType.valueOf(rs.getString("role_lt"));
                RoleLoanType permLt = RoleLoanType.valueOf(rs.getString("perm_lt"));
                if (!RoleRules.fits(roleLt, permLt)) {
                    return rs.getString("code") + "(" + roleLt + ") -> "
                        + rs.getString("perm_code") + "(" + permLt + ")";
                }
                return null;
            }
        );
        assertThat(mismatches).isNotEmpty();
        assertThat(mismatches).allMatch(java.util.Objects::isNull);
    }
}

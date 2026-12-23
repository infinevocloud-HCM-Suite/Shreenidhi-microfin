package com.shreenidhi.microfin.ledger.accounts;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.reports.export.ExportFormat;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Unit tests (U1) for filter/sort/pagination/workspace validation in {@link LoanAccountsQueryService}. */
class LoanAccountsValidationTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-22T05:00:00Z"), ZoneOffset.UTC);

    private ProductCatalog productCatalog;
    private LoanAccountsQueryService service;
    private CurrentUser businessUser;

    @BeforeEach
    void setUp() {
        LedgerRepositories repos = mock(LedgerRepositories.class);
        LoanScopeGuard scopeGuard = mock(LoanScopeGuard.class);
        productCatalog = mock(ProductCatalog.class);
        BorrowerNamePort borrowerNamePort = mock(BorrowerNamePort.class);
        BranchReadService branchReadService = mock(BranchReadService.class);
        LoanOwnership loanOwnership = mock(LoanOwnership.class);

        service = new LoanAccountsQueryService(
            repos, mock(EntityManager.class), scopeGuard, productCatalog, borrowerNamePort, branchReadService,
            loanOwnership, FIXED_CLOCK);

        businessUser = new CurrentUser(
            10L, "staff", "Staff User", LoanType.BUSINESS, Set.of(1L),
            Set.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW));
        when(scopeGuard.resolveScope(businessUser, LoanAccountPermissions.LOAN_ACCOUNT_VIEW))
            .thenReturn(new ScopeFilter(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.ALL, 10L, Set.of(1L)));

        ProductTerms businessProduct = new ProductTerms(
            1L, LoanType.BUSINESS, "BL-1", "Vyapar Plus", new BigDecimal("18.00"),
            RateBasis.MONTHLY, InterestMethod.FLAT, Set.of(RepaymentFrequency.MONTHLY),
            new BigDecimal("10000"), new BigDecimal("100000"),
            BigDecimal.ZERO, BigDecimal.ZERO, 0, 1, 90, 0, 1, false, false, false, true);
        when(productCatalog.productsFor(LoanType.BUSINESS)).thenReturn(List.of(businessProduct));
    }

    @Test // U1
    void rejectsNullWorkspaceWithForbidden() {
        CurrentUser noWorkspace = new CurrentUser(
            10L, "staff", "Staff User", null, Set.of(1L),
            Set.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW));
        LoanAccountFilter emptyFilter = new LoanAccountFilter(null, null, null, null, null, null, null, null, null);
        assertThatThrownBy(() -> service.page(noWorkspace, emptyFilter, 0, 20))
            .isInstanceOf(ForbiddenException.class);
    }

    @Test // U1
    void rejectsInvalidStatusesSortFormatProductIdDateRangesQAndPageSize() {
        assertThatThrownBy(() -> ExportFormat.parse("CSV"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");

        assertInvalidFilter(new LoanAccountFilter(null, null, List.of("PENDING"), null, null, null, null, null, null));
        assertInvalidFilter(new LoanAccountFilter(null, null, null, null, null, null, null, null, "cachedOutstanding,desc"));
        assertInvalidFilter(new LoanAccountFilter(null, null, null, null, null, null, null, null, "principal"));
        assertInvalidFilter(new LoanAccountFilter(null, null, null, null, null, null, null, null, "disbursedOn,sideways"));

        // Product id from GROUP or unknown -> 400 INVALID_FILTER (never 404 NotFoundException)
        assertInvalidFilter(new LoanAccountFilter(null, null, null, 999L, null, null, null, null, null));
        verify(productCatalog, never()).termsOf(any());

        assertInvalidFilter(new LoanAccountFilter(
            null, null, null, null, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 1), null, null, null));
        assertInvalidFilter(new LoanAccountFilter(
            null, null, null, null, null, null, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 1), null));

        assertInvalidFilter(new LoanAccountFilter("a", null, null, null, null, null, null, null, null));
        assertInvalidFilter(new LoanAccountFilter("x".repeat(61), null, null, null, null, null, null, null, null));

        LoanAccountFilter emptyFilter = new LoanAccountFilter(null, null, null, null, null, null, null, null, null);
        assertThatThrownBy(() -> service.page(businessUser, emptyFilter, 0, 0))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_PAGE_SIZE");
        assertThatThrownBy(() -> service.page(businessUser, emptyFilter, 0, 101))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_PAGE_SIZE");
        assertThatThrownBy(() -> service.page(businessUser, emptyFilter, -1, 20))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
    }

    private void assertInvalidFilter(LoanAccountFilter filter) {
        assertThatThrownBy(() -> service.page(businessUser, filter, 0, 20))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
    }
}

package com.shreenidhi.microfin.ledger.collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.collection.api.DueLoanRow;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.handover.CashInHand;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

/** Unit tests (U3) for OWN and BRANCH scope restrictions on Collection endpoints. */
class CollectionScopeTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-22T06:00:00Z"), ZoneOffset.UTC);

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Test
    void enforcesOwnAndBranchScopeRules() {
        BusinessLoanAccountRepository accountRepo = mock(BusinessLoanAccountRepository.class);
        LoanReceiptRepository receiptRepo = mock(LoanReceiptRepository.class);
        when(accountRepo.findAll(any(Specification.class))).thenReturn(List.of());
        when(receiptRepo.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());

        LedgerRepositorySet set = new LedgerRepositorySet(
            accountRepo, null, null, receiptRepo, null,
            null, null, null, null, null, null);
        LedgerRepositories ledgerRepos = mock(LedgerRepositories.class);
        when(ledgerRepos.forType(LoanType.BUSINESS)).thenReturn(set);

        LoanOwnership ownership = mock(LoanOwnership.class);
        when(ownership.heldLoanIds(LoanType.BUSINESS, 10L, TODAY)).thenReturn(Set.of(100L));
        when(ownership.heldPeriods(eq(LoanType.BUSINESS), eq(10L), any(), any())).thenReturn(List.of());
        CashInHand cashInHand = mock(CashInHand.class);
        when(cashInHand.onDate(LoanType.BUSINESS, 10L, TODAY)).thenReturn(BigDecimal.ZERO);

        CollectionQueryService service = new CollectionQueryService(
            ledgerRepos,
            new LoanScopeGuard(ownership),
            ownership,
            mock(BorrowerNamePort.class),
            mock(BranchReadService.class),
            mock(StaffReadService.class),
            cashInHand,
            mock(LookupService.class),
            FIXED_CLOCK);

        CurrentUser ownUser = new CurrentUser(
            10L, "agent", "Agent", LoanType.BUSINESS, Set.of(1L),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.OWN));
        CurrentUser branchUser = new CurrentUser(
            20L, "bm", "Manager", LoanType.BUSINESS, Set.of(1L),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.BRANCH));

        // OWN with foreign heldBy / collectedBy -> 403 SCOPE_NOT_ALLOWED
        assertThatThrownBy(() -> service.summary(ownUser, null, 99L))
            .isInstanceOf(ForbiddenException.class)
            .extracting("code").isEqualTo("SCOPE_NOT_ALLOWED");
        assertThatThrownBy(() -> service.dues(ownUser, null, 99L, null, null, 0, 20, null))
            .isInstanceOf(ForbiddenException.class)
            .extracting("code").isEqualTo("SCOPE_NOT_ALLOWED");
        assertThatThrownBy(() -> service.history(ownUser, null, null, null, 99L, null, true, null, 0, 20))
            .isInstanceOf(ForbiddenException.class)
            .extracting("code").isEqualTo("SCOPE_NOT_ALLOWED");

        // OWN with ANY branchId -> narrows, never 403
        Page<DueLoanRow> ownPage = service.dues(ownUser, 999L, null, null, null, 0, 20, null);
        assertThat(ownPage.getContent()).isEmpty();
        assertThat(service.summary(ownUser, 999L, 10L).loansDueCount()).isZero();
        assertThat(service.history(ownUser, null, null, 999L, 10L, null, true, null, 0, 20).getContent()).isEmpty();

        // BRANCH with foreign branchId -> 403 FORBIDDEN on all 4 endpoints
        assertThatThrownBy(() -> service.summary(branchUser, 2L, null)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.dues(branchUser, 2L, null, null, null, 0, 20, null))
            .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.history(branchUser, null, null, 2L, null, null, true, null, 0, 20))
            .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.collectors(branchUser, 2L)).isInstanceOf(ForbiddenException.class);
    }
}


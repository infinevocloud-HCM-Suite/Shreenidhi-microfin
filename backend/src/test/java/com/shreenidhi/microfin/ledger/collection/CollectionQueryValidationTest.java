package com.shreenidhi.microfin.ledger.collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.handover.CashInHand;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests (U2) for Collection filter, date window, mode, workspace, and collector validation. */
class CollectionQueryValidationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-22T06:00:00Z"), ZoneOffset.UTC);

    private final CollectionQueryService service = new CollectionQueryService(
        mock(LedgerRepositories.class),
        new LoanScopeGuard(mock(LoanOwnership.class)),
        mock(LoanOwnership.class),
        mock(BorrowerNamePort.class),
        mock(BranchReadService.class),
        mock(StaffReadService.class),
        mock(CashInHand.class),
        mock(LookupService.class),
        FIXED_CLOCK);

    private static CurrentUser allUser() {
        return new CurrentUser(
            5L, "admin", "Admin", LoanType.BUSINESS, Set.of(1L),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.ALL));
    }

    @Test
    void rejectsInvalidSearchStatusSortPageSizeModeAndDates() {
        CurrentUser user = allUser();

        // q length 1, >60, and 2-digit query
        assertThatThrownBy(() -> CollectionFilterSupport.validateSearchQuery("a"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
        assertThatThrownBy(() -> CollectionFilterSupport.validateSearchQuery("x".repeat(61)))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
        assertThatThrownBy(() -> CollectionFilterSupport.validateSearchQuery("98"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
        assertThat(CollectionFilterSupport.validateSearchQuery("987")).isEqualTo("987");

        // status / sort / size
        assertThatThrownBy(() -> CollectionFilterSupport.parseStatuses(List.of("UNKNOWN")))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
        assertThatThrownBy(() -> CollectionFilterSupport.parseDuesSort("cachedOutstanding,desc"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
        assertThatThrownBy(() -> CollectionFilterSupport.parseDuesSort("totalDue,asc"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
        assertThatThrownBy(() -> CollectionFilterSupport.validatePageParams(0, 101))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_PAGE_SIZE");
        assertThatThrownBy(() -> CollectionFilterSupport.validatePageParams(-1, 20))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");

        // history dates & mode
        assertThatThrownBy(() -> CollectionFilterSupport.validateHistoryDates(TODAY, TODAY.minusDays(1), TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
        assertThatThrownBy(() -> CollectionFilterSupport.validateHistoryDates(TODAY.minusDays(91), TODAY, TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
        assertThatThrownBy(() -> CollectionFilterSupport.parsePaymentMode("FOO"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
        assertThat(CollectionFilterSupport.parsePaymentMode("cheque")).isEqualTo(PaymentMode.CHEQUE);

        // collectors missing branchId -> 400
        assertThatThrownBy(() -> service.collectors(user, null))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
    }

    @Test
    void rejectsNullWorkspaceWithForbidden() {
        CurrentUser noWs = new CurrentUser(
            5L, "user", "User", null, Set.of(1L),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.ALL));

        assertThatThrownBy(() -> service.summary(noWs, null, null))
            .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.dues(noWs, null, null, null, null, 0, 20, null))
            .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.history(noWs, null, null, null, null, null, true, null, 0, 20))
            .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.collectors(noWs, 1L))
            .isInstanceOf(ForbiddenException.class);
    }
}


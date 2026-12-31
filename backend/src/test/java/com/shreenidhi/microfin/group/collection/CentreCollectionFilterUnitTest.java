package com.shreenidhi.microfin.group.collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.group.collection.api.CentreCollectionItemRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link CentreCollectionService} pure filter and duplicate validation logic (T-53 U2). */
class CentreCollectionFilterUnitTest {

    @Test // U2: meetingDay parsing handles null, ALL, TODAY (+DAILY), explicit days, and rejects invalid
    void resolvesMeetingDayCodesAccurately() {
        LocalDate wednesday = LocalDate.of(2026, 12, 30); // Wednesday

        assertThat(CentreCollectionService.resolveMeetingDayCodes(null, wednesday)).isNull();
        assertThat(CentreCollectionService.resolveMeetingDayCodes("  ", wednesday)).isNull();
        assertThat(CentreCollectionService.resolveMeetingDayCodes("all", wednesday)).isNull();
        assertThat(CentreCollectionService.resolveMeetingDayCodes("today", wednesday))
            .containsExactlyInAnyOrder("WED", "DAILY");
        assertThat(CentreCollectionService.resolveMeetingDayCodes("mon", wednesday))
            .containsExactly("MON");
        assertThat(CentreCollectionService.resolveMeetingDayCodes("DAILY", wednesday))
            .containsExactly("DAILY");

        assertThatThrownBy(() -> CentreCollectionService.resolveMeetingDayCodes("FUNDAY", wednesday))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "INVALID_FILTER");
    }

    @Test // U2: rejects duplicate loanId and duplicate requestId within a single batch
    void rejectsDuplicateLoanIdsAndRequestIds() {
        CentreCollectionItemRequest a = new CentreCollectionItemRequest(
            10L, "req-00000001", new BigDecimal("100.00"), "CASH", null, false);
        CentreCollectionItemRequest dupLoan = new CentreCollectionItemRequest(
            10L, "req-00000002", new BigDecimal("200.00"), "CASH", null, false);
        CentreCollectionItemRequest dupReq = new CentreCollectionItemRequest(
            11L, "req-00000001", new BigDecimal("200.00"), "CASH", null, false);

        assertThatThrownBy(() -> CentreCollectionService.validateNoDuplicates(List.of(a, dupLoan, dupReq)))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> {
                FieldValidationException fve = (FieldValidationException) ex;
                assertThat(fve.getErrors()).extracting("code")
                    .containsExactlyInAnyOrder("DUPLICATE_LOAN", "DUPLICATE_REQUEST_ID");
            });

        CentreCollectionService.validateNoDuplicates(List.of(
            a,
            new CentreCollectionItemRequest(11L, "req-00000003", new BigDecimal("250.00"), "UPI", "UTR-1", false)
        ));
    }
}
